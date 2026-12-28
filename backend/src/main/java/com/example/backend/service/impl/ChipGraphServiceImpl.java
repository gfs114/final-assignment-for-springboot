package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.backend.common.SlugValidator;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.entity.Device;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.service.ChipGraphService;
import com.example.backend.util.ChipSpecMatcher;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.ChipGraphVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

/**
 * 芯片与整机关系图谱服务实现：单次批量加载芯片与整机后在内存按词界匹配，避免 N+1 查询，并接入 Redis 缓存。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChipGraphServiceImpl implements ChipGraphService {

    public static final String CHIP_GRAPH_PREFIX = "chip:graph:";
    private static final long CACHE_TTL_SECONDS = 600L;
    private static final int MAX_LINKED_DEVICES_PER_CHIP = 16;
    private static final int MAX_PEER_CHIPS = 4;

    private static final Set<String> CHIP_CATEGORIES = Set.of("mobile-socs", "cpus", "gpus");
    private static final List<String> MACHINE_CATEGORIES = List.of("phones", "tablets", "laptops");

    private final DeviceMapper deviceMapper;
    private final RedisUtils redisUtils;

    @Override
    public ChipGraphVO getChipGraph(String category) {
        String normalized = (category == null || category.isBlank()) ? "mobile-socs" : category.trim();
        if (!CHIP_CATEGORIES.contains(normalized)) {
            throw new BusinessException(400, "芯片品类仅支持 mobile-socs、cpus 或 gpus");
        }
        String cacheKey = CHIP_GRAPH_PREFIX + normalized;
        try {
            Object cached = redisUtils.get(cacheKey);
            if (cached instanceof ChipGraphVO vo) {
                return vo;
            }
        } catch (Exception ex) {
            log.warn("读取芯片图谱缓存失败 ({}): {}", cacheKey, ex.getMessage());
        }

        ChipGraphVO graph = buildChipGraph(normalized);
        try {
            redisUtils.set(cacheKey, graph, CACHE_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.warn("写入芯片图谱缓存失败 ({}): {}", cacheKey, ex.getMessage());
        }
        return graph;
    }

    @Override
    public void evictChipGraphCache() {
        try {
            redisUtils.deleteByPattern(CHIP_GRAPH_PREFIX + "*");
        } catch (Exception ex) {
            log.warn("清理芯片图谱缓存失败: {}", ex.getMessage());
        }
    }

    private ChipGraphVO buildChipGraph(String category) {
        List<Device> chips = deviceMapper.selectList(new LambdaQueryWrapper<Device>()
                .select(Device::getId, Device::getSlug, Device::getCategory, Device::getBrand,
                        Device::getName, Device::getReleased, Device::getPrice, Device::getPriceValue,
                        Device::getImage, Device::getSpecs)
                .eq(Device::getCategory, category)
                .orderByDesc(Device::getReleased)
                .orderByDesc(Device::getId));

        // 仅加载对应可能搭载该芯片品类的终端设备，单次查询完成全量映射。
        List<String> targetMachines = "gpus".equals(category)
                ? List.of("laptops")
                : MACHINE_CATEGORIES;
        List<Device> machines = deviceMapper.selectList(new LambdaQueryWrapper<Device>()
                .select(Device::getId, Device::getSlug, Device::getCategory, Device::getBrand,
                        Device::getName, Device::getReleased, Device::getPrice, Device::getPriceValue,
                        Device::getImage, Device::getSpecs)
                .in(Device::getCategory, targetMachines)
                .orderByDesc(Device::getReleased)
                .orderByDesc(Device::getId));

        Map<Long, List<Device>> linkedMap = new HashMap<>(chips.size() * 2);
        for (Device machine : machines) {
            String chipText = ChipSpecMatcher.extractChipSpecText(machine.getSpecs());
            if (chipText.isEmpty()) {
                continue;
            }
            List<Device> matched = ChipSpecMatcher.matchChipsInSpecText(chipText, chips);
            for (Device chip : matched) {
                linkedMap.computeIfAbsent(chip.getId(), k -> new ArrayList<>()).add(machine);
            }
        }

        Map<String, List<ChipGraphVO.ChipNodeVO>> brandGroups = new LinkedHashMap<>();
        List<ChipGraphVO.ChipNodeVO> allNodes = new ArrayList<>(chips.size());
        TreeSet<String> years = new TreeSet<>(Comparator.reverseOrder());
        Map<String, Double> processOrder = new LinkedHashMap<>();
        int totalLinked = 0;

        for (Device chip : chips) {
            Map<String, String> specs = chip.getSpecs() != null
                    ? new LinkedHashMap<>(chip.getSpecs())
                    : new LinkedHashMap<>();
            Double processNm = ChipSpecMatcher.extractProcessNm(specs);
            String processNode = ChipSpecMatcher.formatProcessNode(processNm);
            String year = ChipSpecMatcher.extractReleaseYear(chip.getReleased());
            if (!"未知".equals(year)) {
                years.add(year);
            }
            if (processNm != null) {
                processOrder.putIfAbsent(processNode, processNm);
            }

            List<Device> rawLinked = linkedMap.getOrDefault(chip.getId(), List.of());
            totalLinked += rawLinked.size();
            BigDecimal minPrice = null;
            BigDecimal maxPrice = null;
            for (Device m : rawLinked) {
                if (m.getPriceValue() != null && m.getPriceValue().compareTo(BigDecimal.ZERO) > 0) {
                    if (minPrice == null || m.getPriceValue().compareTo(minPrice) < 0) {
                        minPrice = m.getPriceValue();
                    }
                    if (maxPrice == null || m.getPriceValue().compareTo(maxPrice) > 0) {
                        maxPrice = m.getPriceValue();
                    }
                }
            }
            String priceRangeText = formatPriceRange(minPrice, maxPrice);

            List<ChipGraphVO.ChipLinkedDeviceVO> linkedVOs = new ArrayList<>();
            int limit = Math.min(rawLinked.size(), MAX_LINKED_DEVICES_PER_CHIP);
            for (int i = 0; i < limit; i++) {
                Device m = rawLinked.get(i);
                linkedVOs.add(new ChipGraphVO.ChipLinkedDeviceVO(
                        m.getId(),
                        m.getSlug(),
                        m.getName(),
                        m.getBrand(),
                        m.getCategory(),
                        m.getReleased(),
                        m.getPrice(),
                        m.getPriceValue(),
                        StorageUrlNormalizer.normalize(m.getImage())
                ));
            }

            ChipGraphVO.ChipNodeVO node = new ChipGraphVO.ChipNodeVO(
                    chip.getId(),
                    chip.getSlug(),
                    chip.getCategory(),
                    chip.getBrand(),
                    chip.getName(),
                    chip.getReleased(),
                    year,
                    chip.getPrice(),
                    chip.getPriceValue(),
                    StorageUrlNormalizer.normalize(chip.getImage()),
                    processNode,
                    processNm,
                    ChipSpecMatcher.extractMaxFreqText(specs),
                    ChipSpecMatcher.extractCoreSummary(specs),
                    ChipSpecMatcher.extractArchitecture(specs),
                    specs,
                    rawLinked.size(),
                    priceRangeText,
                    minPrice,
                    maxPrice,
                    linkedVOs,
                    new ArrayList<>()
            );
            allNodes.add(node);
            String brand = (chip.getBrand() == null || chip.getBrand().isBlank()) ? "其他" : chip.getBrand().trim();
            brandGroups.computeIfAbsent(brand, k -> new ArrayList<>()).add(node);
        }

        // 为每颗芯片计算同代/邻代竞品芯片，确保桌面 CPU 与独立显卡等无整机关联节点也有高价值横向探索路径。
        attachPeerChips(allNodes);

        List<ChipGraphVO.ChipBrandLaneVO> lanes = new ArrayList<>();
        for (Map.Entry<String, List<ChipGraphVO.ChipNodeVO>> entry : brandGroups.entrySet()) {
            List<ChipGraphVO.ChipNodeVO> laneChips = entry.getValue();
            int laneLinked = laneChips.stream().mapToInt(ChipGraphVO.ChipNodeVO::getLinkedDeviceCount).sum();
            lanes.add(new ChipGraphVO.ChipBrandLaneVO(
                    entry.getKey(),
                    laneChips.size(),
                    laneLinked,
                    new ArrayList<>(laneChips)
            ));
        }
        // 品牌泳道按“关联整机数 + 芯片规模”优先排序，让主流厂商稳居视野前列。
        lanes.sort(Comparator.comparingInt((ChipGraphVO.ChipBrandLaneVO l) -> l.getLinkedDeviceCount() > 0 ? 1 : 0).reversed()
                .thenComparing(Comparator.comparingInt(ChipGraphVO.ChipBrandLaneVO::getChipCount).reversed())
                .thenComparing(ChipGraphVO.ChipBrandLaneVO::getBrand));

        List<String> availableBrands = new ArrayList<>(lanes.size());
        for (ChipGraphVO.ChipBrandLaneVO lane : lanes) {
            availableBrands.add(lane.getBrand());
        }
        List<String> availableProcessNodes = processOrder.entrySet().stream()
                .sorted(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);

        return new ChipGraphVO(
                category,
                SlugValidator.categoryLabel(category),
                allNodes.size(),
                totalLinked,
                availableBrands,
                new ArrayList<>(years),
                availableProcessNodes,
                lanes
        );
    }

    private void attachPeerChips(List<ChipGraphVO.ChipNodeVO> allNodes) {
        for (ChipGraphVO.ChipNodeVO node : allNodes) {
            int targetYear = parseYearInt(node.getYear());
            List<ChipGraphVO.ChipNodeVO> scored = new ArrayList<>();
            for (ChipGraphVO.ChipNodeVO other : allNodes) {
                if (other.getId().equals(node.getId())) {
                    continue;
                }
                int otherYear = parseYearInt(other.getYear());
                if (targetYear > 0 && otherYear > 0 && Math.abs(targetYear - otherYear) > 1) {
                    continue;
                }
                scored.add(other);
            }
            scored.sort(Comparator
                    // 优先挑选跨品牌同年同制程竞品，再考虑同品牌相邻款
                    .comparingInt((ChipGraphVO.ChipNodeVO o) -> !equalsIgnoreCase(o.getBrand(), node.getBrand()) ? 0 : 1)
                    .thenComparingInt(o -> Math.abs(parseYearInt(o.getYear()) - targetYear))
                    .thenComparingDouble(o -> processDistance(o.getProcessNm(), node.getProcessNm()))
                    .thenComparing(Comparator.comparingInt(ChipGraphVO.ChipNodeVO::getLinkedDeviceCount).reversed()));

            List<ChipGraphVO.ChipPeerVO> peers = new ArrayList<>();
            int limit = Math.min(scored.size(), MAX_PEER_CHIPS);
            for (int i = 0; i < limit; i++) {
                ChipGraphVO.ChipNodeVO p = scored.get(i);
                peers.add(new ChipGraphVO.ChipPeerVO(
                        p.getId(),
                        p.getSlug(),
                        p.getBrand(),
                        p.getName(),
                        p.getReleased(),
                        p.getProcessNode(),
                        p.getMaxFreqText()
                ));
            }
            node.setPeerChips(peers);
        }
    }

    private int parseYearInt(String year) {
        try {
            return Integer.parseInt(year);
        } catch (Exception ex) {
            return -1;
        }
    }

    private double processDistance(Double a, Double b) {
        if (a == null || b == null) {
            return 5.0;
        }
        return Math.abs(a - b);
    }

    private boolean equalsIgnoreCase(String a, String b) {
        return a != null && b != null && a.equalsIgnoreCase(b);
    }

    private String formatPriceRange(BigDecimal min, BigDecimal max) {
        if (min == null || max == null) {
            return "";
        }
        long minVal = min.longValue();
        long maxVal = max.longValue();
        if (minVal == maxVal) {
            return "¥" + minVal;
        }
        return "¥" + minVal + " – ¥" + maxVal;
    }

}
