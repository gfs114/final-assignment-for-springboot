package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.common.SlugValidator;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.dto.DevicePageQueryDTO;
import com.example.backend.dto.DeviceSaveDTO;
import com.example.backend.dto.DeviceSkuSaveDTO;
import com.example.backend.entity.Article;
import com.example.backend.entity.Brand;
import com.example.backend.entity.Device;
import com.example.backend.entity.DeviceSku;
import com.example.backend.entity.UserFavorite;
import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.mapper.BrandMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.DeviceSkuMapper;
import com.example.backend.mapper.UserFavoriteMapper;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.CategoryStatVO;
import com.example.backend.vo.CompareVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailVO;
import com.example.backend.vo.DeviceSkuVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceServiceImpl extends ServiceImpl<DeviceMapper, Device> implements DeviceService {

    private static final String DEVICE_SLUG_PREFIX = "device:slug:";
    private static final String DEVICE_ID_PREFIX = "device:id:";
    private static final String DEVICE_STATS_KEY = "device:stats:category";
    private static final String DEVICE_HOT_PREFIX = "device:hot:";
    private static final long CACHE_TTL_SECONDS = 3600L;
    private static final Set<String> MACHINE_CATEGORIES = Set.of("phones", "tablets", "laptops");
    private static final Set<String> CHIP_CATEGORIES = Set.of("mobile-socs", "cpus", "gpus");

    private final BrandMapper brandMapper;
    private final ArticleMapper articleMapper;
    private final DeviceSkuMapper deviceSkuMapper;
    private final UserFavoriteMapper userFavoriteMapper;
    private final BrandService brandService;
    private final RedisUtils redisUtils;

    @Override
    @SuppressWarnings("unchecked")
    public List<CategoryStatVO> getCategoryStats() {
        try {
            Object cached = redisUtils.get(DEVICE_STATS_KEY);
            if (cached instanceof List<?> list) {
                return (List<CategoryStatVO>) list;
            }
        } catch (Exception ex) {
            log.warn("读取品类统计缓存失败: {}", ex.getMessage());
        }

        List<Map<String, Object>> rows = baseMapper.countGroupByCategory();
        Map<String, Long> countMap = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object catObj = row.get("category");
            Object cntObj = row.get("cnt");
            if (catObj != null && cntObj instanceof Number num) {
                countMap.put(catObj.toString(), num.longValue());
            }
        }
        List<CategoryStatVO> result = new ArrayList<>();
        for (Map.Entry<String, String> entry : SlugValidator.categoryLabels().entrySet()) {
            String slug = entry.getKey();
            result.add(new CategoryStatVO(slug, entry.getValue(), countMap.getOrDefault(slug, 0L)));
        }
        try {
            redisUtils.set(DEVICE_STATS_KEY, result, CACHE_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.warn("写入品类统计缓存失败: {}", ex.getMessage());
        }
        return result;
    }

    @Override
    public PageVO<DeviceBriefVO> pageDevices(DevicePageQueryDTO query) {
        int safePage = query.getPageNum() != null ? Math.max(1, query.getPageNum()) : 1;
        int safeSize = query.getPageSize() != null ? Math.max(1, Math.min(100, query.getPageSize())) : 20;
        if (query.getCategory() != null && !query.getCategory().isBlank()) {
            SlugValidator.validateCategory(query.getCategory().trim());
        }
        if (query.getYearFrom() != null && query.getYearTo() != null && query.getYearFrom() > query.getYearTo()) {
            throw new BusinessException(400, "起始年份不能大于结束年份");
        }
        if (query.getMinPrice() != null && query.getMaxPrice() != null
                && query.getMinPrice().compareTo(query.getMaxPrice()) > 0) {
            throw new BusinessException(400, "最低价格不能大于最高价格");
        }

        QueryWrapper<Device> wrapper = new QueryWrapper<>();
        if (query.getCategory() != null && !query.getCategory().isBlank()) {
            wrapper.eq("category", query.getCategory().trim());
        }
        if (query.getBrand() != null && !query.getBrand().isBlank()) {
            String brand = query.getBrand().trim();
            boolean includeSub = query.getIncludeSubBrands() == null || Boolean.TRUE.equals(query.getIncludeSubBrands());
            if (includeSub) {
                wrapper.and(q -> q.eq("brand", brand)
                        .or().eq("parent_brand", brand)
                        .or().eq("root_brand", brand));
            } else {
                wrapper.eq("brand", brand);
            }
        }
        if (query.getKeyword() != null && !query.getKeyword().isBlank()) {
            String kw = query.getKeyword().trim();
            wrapper.and(q -> q.like("name", kw)
                    .or().like("brand", kw)
                    .or().like("summary", kw));
        }
        if (query.getYearFrom() != null) {
            wrapper.ge("released", query.getYearFrom() + "-01");
        }
        if (query.getYearTo() != null) {
            wrapper.le("released", query.getYearTo() + "-12");
        }
        if (query.getMinPrice() != null) {
            wrapper.isNotNull("price_value").ge("price_value", query.getMinPrice());
        }
        if (query.getMaxPrice() != null) {
            wrapper.isNotNull("price_value").le("price_value", query.getMaxPrice());
        }

        boolean asc = Boolean.TRUE.equals(query.getIsAsc());
        String orderBy = query.getOrderBy() != null ? query.getOrderBy() : "released";
        switch (orderBy) {
            case "priceValue" -> wrapper.orderBy(true, true, "price_value IS NULL")
                    .orderBy(true, asc, "price_value")
                    .orderByDesc("id");
            case "id" -> wrapper.orderBy(true, asc, "id");
            default -> wrapper.orderBy(true, asc, "released").orderByDesc("id");
        }

        Page<Device> page = page(new Page<>(safePage, safeSize), wrapper);
        List<DeviceBriefVO> records = page.getRecords().stream().map(this::toBriefVO).toList();
        return PageVO.of(page, records);
    }

    @Override
    public List<DeviceBriefVO> getHotDevices(String category, int limit) {
        if (limit < 1 || limit > 20) {
            throw new BusinessException(400, "热门设备数量 limit 需在 1 到 20 之间");
        }
        String normalizedCategory = (category != null && !category.isBlank()) ? category.trim() : null;
        if (normalizedCategory != null) {
            SlugValidator.validateCategory(normalizedCategory);
        }
        String hotKey = DEVICE_HOT_PREFIX + (normalizedCategory != null ? normalizedCategory : "all");
        List<DeviceBriefVO> result = new ArrayList<>();
        Set<Long> seenIds = new LinkedHashSet<>();

        try {
            List<String> memberIds = redisUtils.zReverseRange(hotKey, 0, (long) limit * 2 - 1);
            List<Long> parsedIds = new ArrayList<>();
            for (String raw : memberIds) {
                try {
                    parsedIds.add(Long.parseLong(raw));
                } catch (NumberFormatException ignored) {
                }
            }
            if (!parsedIds.isEmpty()) {
                List<Device> devices = listByIds(parsedIds);
                Map<Long, Device> map = new LinkedHashMap<>();
                for (Device d : devices) {
                    map.put(d.getId(), d);
                }
                for (Long id : parsedIds) {
                    Device d = map.get(id);
                    if (d != null && (normalizedCategory == null || normalizedCategory.equals(d.getCategory()))) {
                        result.add(toBriefVO(d));
                        seenIds.add(d.getId());
                        if (result.size() >= limit) {
                            return result;
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("读取热门榜 ZSet 失败: {}", ex.getMessage());
        }

        int remain = limit - result.size();
        if (remain > 0) {
            LambdaQueryWrapper<Device> fallback = new LambdaQueryWrapper<>();
            if (normalizedCategory != null) {
                fallback.eq(Device::getCategory, normalizedCategory);
            }
            if (!seenIds.isEmpty()) {
                fallback.notIn(Device::getId, seenIds);
            }
            fallback.orderByDesc(Device::getReleased).orderByDesc(Device::getId);
            Page<Device> fallbackPage = page(new Page<>(1, remain), fallback);
            for (Device d : fallbackPage.getRecords()) {
                result.add(toBriefVO(d));
            }
        }
        return result;
    }

    @Override
    public DeviceDetailVO getDetailBySlug(String slug) {
        String cacheKey = DEVICE_SLUG_PREFIX + slug;
        DeviceDetailVO cached = readDetailCache(cacheKey);
        if (cached != null) {
            recordHeat(cached.getId(), cached.getCategory());
            return cached;
        }
        Device device = getOne(new LambdaQueryWrapper<Device>().eq(Device::getSlug, slug));
        if (device == null) {
            throw new ResourceNotFoundException("设备", "slug", slug);
        }
        DeviceDetailVO detail = buildDetailVO(device);
        writeDetailCache(detail);
        recordHeat(detail.getId(), detail.getCategory());
        return detail;
    }

    @Override
    public DeviceDetailVO getDetailById(Long id) {
        String cacheKey = DEVICE_ID_PREFIX + id;
        DeviceDetailVO cached = readDetailCache(cacheKey);
        if (cached != null) {
            recordHeat(cached.getId(), cached.getCategory());
            return cached;
        }
        Device device = getById(id);
        if (device == null) {
            throw new ResourceNotFoundException("设备", "id", id);
        }
        DeviceDetailVO detail = buildDetailVO(device);
        writeDetailCache(detail);
        recordHeat(detail.getId(), detail.getCategory());
        return detail;
    }

    @Override
    public CompareVO compareDevices(String idsParam) {
        if (idsParam == null || idsParam.isBlank()) {
            throw new BusinessException(400, "请选择 2 至 4 台设备进行对比");
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (String part : idsParam.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                uniqueIds.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ex) {
                throw new BusinessException(400, "设备 ID 格式不正确: " + trimmed);
            }
        }
        if (uniqueIds.size() < 2 || uniqueIds.size() > 4) {
            throw new BusinessException(400, "请选择 2 至 4 台设备进行对比");
        }
        List<DeviceDetailVO> devices = new ArrayList<>(uniqueIds.size());
        String category = null;
        Set<String> specKeys = new LinkedHashSet<>();
        for (Long id : uniqueIds) {
            DeviceDetailVO detail = getDetailById(id);
            if (category == null) {
                category = detail.getCategory();
            } else if (!category.equals(detail.getCategory())) {
                throw new BusinessException(400, "仅支持同品类设备对比");
            }
            if (detail.getSpecs() != null) {
                specKeys.addAll(detail.getSpecs().keySet());
            }
            devices.add(detail);
        }
        return new CompareVO(category, devices, new ArrayList<>(specKeys));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DeviceDetailVO createDevice(DeviceSaveDTO dto) {
        String slug = dto.getSlug().trim();
        String category = dto.getCategory().trim();
        String name = dto.getName().trim();
        SlugValidator.validateSlug(slug);
        SlugValidator.validateCategory(category);

        if (baseMapper.countAllBySlug(slug) > 0) {
            throw new BusinessException(400, "设备 slug 已被占用（含已删除历史记录），请更换 slug");
        }
        if (baseMapper.countAllByCategoryAndName(category, name) > 0) {
            throw new BusinessException(400, "该品类下已存在同名设备（含已删除历史记录），请更换名称");
        }

        Device device = new Device();
        applySaveDto(device, dto, slug, category, name);
        device.setDeleted(0);
        save(device);
        if (dto.getSkus() != null) {
            replaceDeviceSkus(device.getId(), dto.getSkus());
        }

        evictSummaryCaches();
        DeviceDetailVO detail = buildDetailVO(device);
        writeDetailCache(detail);
        return detail;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DeviceDetailVO updateDevice(Long id, DeviceSaveDTO dto) {
        Device existing = getById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("设备", "id", id);
        }
        String oldSlug = existing.getSlug();
        String slug = dto.getSlug().trim();
        String category = dto.getCategory().trim();
        String name = dto.getName().trim();
        SlugValidator.validateSlug(slug);
        SlugValidator.validateCategory(category);

        if (baseMapper.countAllBySlugExcludeId(slug, id) > 0) {
            throw new BusinessException(400, "设备 slug 已被占用（含已删除历史记录），请更换 slug");
        }
        if (baseMapper.countAllByCategoryAndNameExcludeId(category, name, id) > 0) {
            throw new BusinessException(400, "该品类下已存在同名设备（含已删除历史记录），请更换名称");
        }

        applySaveDto(existing, dto, slug, category, name);
        updateById(existing);
        if (dto.getSkus() != null) {
            replaceDeviceSkus(id, dto.getSkus());
        }

        evictSingleDeviceCache(id, oldSlug);
        if (!oldSlug.equals(slug)) {
            evictSingleDeviceCache(id, slug);
        }
        evictSummaryCaches();

        Device refreshed = getById(id);
        return buildDetailVO(refreshed);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDevice(Long id) {
        Device existing = getById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("设备", "id", id);
        }
        deleteDeviceRecords(List.of(existing));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchDeleteDevices(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        Set<Long> uniqueIds = new LinkedHashSet<>(ids);
        List<Device> existing = listByIds(uniqueIds);
        if (existing.isEmpty()) {
            return 0;
        }
        deleteDeviceRecords(existing);
        return existing.size();
    }

    private void deleteDeviceRecords(List<Device> targets) {
        List<Long> targetIds = targets.stream().map(Device::getId).toList();
        deviceSkuMapper.delete(new LambdaQueryWrapper<DeviceSku>().in(DeviceSku::getDeviceId, targetIds));
        userFavoriteMapper.delete(new LambdaQueryWrapper<UserFavorite>().in(UserFavorite::getDeviceId, targetIds));
        removeByIds(targetIds);
        for (Device item : targets) {
            evictSingleDeviceCache(item.getId(), item.getSlug());
        }
        evictSummaryCaches();
        try {
            for (Device item : targets) {
                String member = String.valueOf(item.getId());
                redisUtils.zRemove(DEVICE_HOT_PREFIX + "all", member);
                if (item.getCategory() != null) {
                    redisUtils.zRemove(DEVICE_HOT_PREFIX + item.getCategory(), member);
                }
            }
        } catch (Exception ex) {
            log.warn("移出热门榜失败: {}", ex.getMessage());
        }
    }

    @Override
    public DeviceBriefVO toBriefVO(Device device) {
        return new DeviceBriefVO(
                device.getId(),
                device.getSlug(),
                device.getCategory(),
                device.getBrand(),
                device.getParentBrand(),
                device.getRootBrand(),
                device.getName(),
                device.getReleased(),
                device.getPrice(),
                device.getPriceValue(),
                device.getSummary(),
                StorageUrlNormalizer.normalize(device.getImage())
        );
    }

    @Override
    public void evictDeviceDetailCacheById(Long id) {
        if (id == null) {
            return;
        }
        Device device = getById(id);
        if (device != null) {
            evictSingleDeviceCache(id, device.getSlug());
        } else {
            try {
                redisUtils.delete(DEVICE_ID_PREFIX + id);
            } catch (Exception ignored) {
            }
        }
    }

    private void applySaveDto(Device device, DeviceSaveDTO dto, String slug, String category, String name) {
        String brandName = dto.getBrand().trim();
        String parentBrand = dto.getParentBrand() != null && !dto.getParentBrand().isBlank()
                ? dto.getParentBrand().trim() : null;
        String rootBrand = dto.getRootBrand() != null && !dto.getRootBrand().isBlank()
                ? dto.getRootBrand().trim() : null;
        if (parentBrand == null && rootBrand == null) {
            Brand brandEntity = brandMapper.selectOne(new LambdaQueryWrapper<Brand>().eq(Brand::getName, brandName));
            if (brandEntity != null) {
                parentBrand = brandEntity.getParentName();
                rootBrand = brandEntity.getRootName() != null && !brandEntity.getRootName().isBlank()
                        ? brandEntity.getRootName() : brandName;
            } else {
                rootBrand = brandName;
            }
        } else if (rootBrand == null) {
            rootBrand = parentBrand != null ? parentBrand : brandName;
        }

        device.setSlug(slug);
        device.setCategory(category);
        device.setBrand(brandName);
        device.setParentBrand(parentBrand);
        device.setRootBrand(rootBrand);
        device.setName(name);
        device.setReleased(dto.getReleased() != null ? dto.getReleased().trim() : "");
        BigDecimal resolvedPriceValue = dto.getPriceValue();
        String resolvedPrice = dto.getPrice() != null && !dto.getPrice().isBlank() ? dto.getPrice().trim() : null;
        if ((resolvedPriceValue == null || resolvedPrice == null) && dto.getSkus() != null && !dto.getSkus().isEmpty()) {
            BigDecimal minSkuPrice = null;
            int pricedCount = 0;
            for (DeviceSkuSaveDTO sku : dto.getSkus()) {
                if (sku != null && sku.getPriceValue() != null) {
                    pricedCount++;
                    if (minSkuPrice == null || sku.getPriceValue().compareTo(minSkuPrice) < 0) {
                        minSkuPrice = sku.getPriceValue();
                    }
                }
            }
            if (minSkuPrice != null) {
                if (resolvedPriceValue == null) {
                    resolvedPriceValue = minSkuPrice;
                }
                if (resolvedPrice == null) {
                    resolvedPrice = "¥" + formatPriceDecimal(minSkuPrice) + (pricedCount > 1 ? " 起" : "");
                }
            }
        }
        device.setPrice(resolvedPrice != null ? resolvedPrice : "暂无报价");
        device.setPriceValue(resolvedPriceValue);
        device.setSummary(dto.getSummary() != null ? dto.getSummary().trim() : "");
        device.setSpecs(dto.getSpecs() != null ? new LinkedHashMap<>(dto.getSpecs()) : new LinkedHashMap<>());
        device.setImage(dto.getImage() != null ? dto.getImage().trim() : "");
        device.setSource(dto.getSource() != null && !dto.getSource().isBlank() ? dto.getSource().trim() : "admin");
    }

    private DeviceDetailVO buildDetailVO(Device device) {
        DeviceDetailVO vo = new DeviceDetailVO();
        vo.setId(device.getId());
        vo.setSlug(device.getSlug());
        vo.setCategory(device.getCategory());
        vo.setBrand(device.getBrand());
        vo.setParentBrand(device.getParentBrand());
        vo.setRootBrand(device.getRootBrand());
        vo.setName(device.getName());
        vo.setReleased(device.getReleased());
        vo.setPrice(device.getPrice());
        vo.setPriceValue(device.getPriceValue());
        vo.setSummary(device.getSummary());
        vo.setImage(StorageUrlNormalizer.normalize(device.getImage()));
        vo.setSpecs(device.getSpecs() != null ? new LinkedHashMap<>(device.getSpecs()) : new LinkedHashMap<>());
        vo.setSkus(findDeviceSkus(device.getId()));
        vo.setSource(device.getSource());
        vo.setCreatedAt(device.getCreatedAt());
        vo.setUpdatedAt(device.getUpdatedAt());
        vo.setBrandInfo(brandService.findBrandInfoByName(device.getBrand()));
        vo.setRelatedChips(findRelatedChips(device));
        vo.setRelatedDevices(findRelatedDevices(device));
        vo.setRelatedArticles(findRelatedArticles(device.getId()));
        vo.setSimilarDevices(findSimilarDevices(device));
        return vo;
    }

    private List<DeviceSkuVO> findDeviceSkus(Long deviceId) {
        if (deviceId == null) {
            return new ArrayList<>();
        }
        List<DeviceSku> rows = deviceSkuMapper.selectList(new LambdaQueryWrapper<DeviceSku>()
                .eq(DeviceSku::getDeviceId, deviceId)
                .orderByAsc(DeviceSku::getSortOrder)
                .orderByAsc(DeviceSku::getId));
        List<DeviceSkuVO> result = new ArrayList<>(rows.size());
        for (DeviceSku row : rows) {
            result.add(new DeviceSkuVO(
                    row.getId(),
                    row.getRam(),
                    row.getRom(),
                    row.getEdition(),
                    row.getLabel(),
                    row.getPrice(),
                    row.getPriceValue(),
                    row.getZolId(),
                    row.getSortOrder()
            ));
        }
        return result;
    }

    private void replaceDeviceSkus(Long deviceId, List<DeviceSkuSaveDTO> skus) {
        List<DeviceSku> prepared = new ArrayList<>();
        Set<String> seenLabels = new LinkedHashSet<>();
        int order = 0;
        for (DeviceSkuSaveDTO item : skus) {
            if (item == null) {
                continue;
            }
            String ram = trimOrEmpty(item.getRam());
            String rom = trimOrEmpty(item.getRom());
            String edition = trimOrEmpty(item.getEdition());
            String label = trimOrEmpty(item.getLabel());
            if (label.isEmpty()) {
                label = buildSkuLabel(ram, rom, edition);
            }
            if (label.isEmpty()) {
                throw new BusinessException(400, "配置标签或 RAM/ROM 不能同时为空");
            }
            if (!seenLabels.add(label)) {
                throw new BusinessException(400, "同一设备存在重复配置标签: " + label);
            }
            BigDecimal pv = item.getPriceValue();
            String priceText = trimOrEmpty(item.getPrice());
            if (priceText.isEmpty()) {
                priceText = pv != null ? "¥" + formatPriceDecimal(pv) : "暂无报价";
            }
            DeviceSku entity = new DeviceSku();
            entity.setDeviceId(deviceId);
            entity.setRam(ram);
            entity.setRom(rom);
            entity.setEdition(edition);
            entity.setLabel(label);
            entity.setPrice(priceText);
            entity.setPriceValue(pv);
            entity.setZolId(item.getZolId());
            entity.setSortOrder(item.getSortOrder() != null ? item.getSortOrder() : order);
            prepared.add(entity);
            order++;
        }
        deviceSkuMapper.delete(new LambdaQueryWrapper<DeviceSku>().eq(DeviceSku::getDeviceId, deviceId));
        for (DeviceSku entity : prepared) {
            deviceSkuMapper.insert(entity);
        }
    }

    private String buildSkuLabel(String ram, String rom, String edition) {
        String memPart = "";
        if (!ram.isEmpty() && !rom.isEmpty()) {
            memPart = ram + "+" + rom;
        } else if (!ram.isEmpty()) {
            memPart = ram;
        } else if (!rom.isEmpty()) {
            memPart = rom;
        }
        if (!edition.isEmpty() && !memPart.isEmpty()) {
            return edition + " / " + memPart;
        }
        return !memPart.isEmpty() ? memPart : edition;
    }

    private String trimOrEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private String formatPriceDecimal(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private List<DeviceBriefVO> findRelatedChips(Device device) {
        if (!MACHINE_CATEGORIES.contains(device.getCategory()) || device.getSpecs() == null || device.getSpecs().isEmpty()) {
            return new ArrayList<>();
        }
        StringBuilder chipTextBuilder = new StringBuilder();
        for (Map.Entry<String, String> entry : device.getSpecs().entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            if (key == null || val == null || val.isBlank()) {
                continue;
            }
            String lowerKey = key.toLowerCase(Locale.ROOT);
            if (lowerKey.contains("处理器") || lowerKey.contains("芯片") || lowerKey.contains("cpu")
                    || lowerKey.contains("soc") || lowerKey.contains("显卡") || lowerKey.contains("gpu")) {
                chipTextBuilder.append(' ').append(val);
            }
        }
        String chipText = chipTextBuilder.toString().trim().toLowerCase(Locale.ROOT);
        if (chipText.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> targetCategories = "laptops".equals(device.getCategory())
                ? List.of("cpus", "gpus", "mobile-socs")
                : List.of("mobile-socs", "cpus");
        List<Device> candidates = list(new LambdaQueryWrapper<Device>()
                .select(Device::getId, Device::getSlug, Device::getCategory, Device::getBrand,
                        Device::getParentBrand, Device::getRootBrand, Device::getName,
                        Device::getReleased, Device::getPrice, Device::getPriceValue,
                        Device::getSummary, Device::getImage)
                .in(Device::getCategory, targetCategories));
        List<Device> matched = new ArrayList<>();
        for (Device chip : candidates) {
            if (chip.getName() == null || chip.getName().isBlank()) {
                continue;
            }
            String fullName = chip.getName().toLowerCase(Locale.ROOT);
            String shortName = stripBrandPrefix(chip.getName(), chip.getBrand()).toLowerCase(Locale.ROOT);
            if (chipText.contains(fullName) || (shortName.length() >= 4 && chipText.contains(shortName))) {
                matched.add(chip);
            }
        }
        matched.sort(Comparator.comparingInt((Device d) -> d.getName().length()).reversed());
        List<DeviceBriefVO> result = new ArrayList<>();
        for (Device chip : matched) {
            result.add(toBriefVO(chip));
            if (result.size() >= 6) {
                break;
            }
        }
        return result;
    }

    private List<DeviceBriefVO> findRelatedDevices(Device device) {
        if (!CHIP_CATEGORIES.contains(device.getCategory()) || device.getName() == null || device.getName().isBlank()) {
            return new ArrayList<>();
        }
        String keyword = stripBrandPrefix(device.getName(), device.getBrand());
        if (keyword.length() < 3) {
            keyword = device.getName();
        }
        List<Device> matched = baseMapper.findDevicesByChipKeyword(keyword, 12);
        return matched.stream().map(this::toBriefVO).toList();
    }

    private String stripBrandPrefix(String name, String brand) {
        if (brand != null && !brand.isBlank() && name.startsWith(brand)) {
            return name.substring(brand.length()).trim();
        }
        return name.trim();
    }

    private List<ArticleBriefVO> findRelatedArticles(Long deviceId) {
        List<Article> articles = articleMapper.selectList(new LambdaQueryWrapper<Article>()
                .eq(Article::getRelatedDeviceId, deviceId)
                .eq(Article::getStatus, 1)
                .orderByDesc(Article::getCreatedAt)
                .last("LIMIT 5"));
        List<ArticleBriefVO> result = new ArrayList<>(articles.size());
        for (Article article : articles) {
            result.add(new ArticleBriefVO(
                    article.getId(),
                    article.getTitle(),
                    article.getCategory(),
                    article.getSummary(),
                    StorageUrlNormalizer.normalize(article.getCoverImage()),
                    article.getRelatedDeviceId(),
                    article.getAuthorId(),
                    article.getViewCount(),
                    article.getStatus(),
                    article.getCreatedAt()
            ));
        }
        return result;
    }

    private List<DeviceBriefVO> findSimilarDevices(Device device) {
        List<Device> sameBrand = page(new Page<>(1, 6), new LambdaQueryWrapper<Device>()
                .eq(Device::getCategory, device.getCategory())
                .eq(Device::getBrand, device.getBrand())
                .ne(Device::getId, device.getId())
                .orderByDesc(Device::getReleased)
                .orderByDesc(Device::getId)).getRecords();
        List<DeviceBriefVO> result = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        seen.add(device.getId());
        for (Device item : sameBrand) {
            result.add(toBriefVO(item));
            seen.add(item.getId());
        }
        if (result.size() < 6) {
            List<Device> others = page(new Page<>(1, 6 - result.size()), new LambdaQueryWrapper<Device>()
                    .eq(Device::getCategory, device.getCategory())
                    .notIn(Device::getId, seen)
                    .orderByDesc(Device::getReleased)
                    .orderByDesc(Device::getId)).getRecords();
            for (Device item : others) {
                result.add(toBriefVO(item));
            }
        }
        return result;
    }

    private DeviceDetailVO readDetailCache(String key) {
        try {
            Object cached = redisUtils.get(key);
            if (cached instanceof DeviceDetailVO vo) {
                return vo;
            }
        } catch (Exception ex) {
            log.warn("读取设备详情缓存失败 ({}): {}", key, ex.getMessage());
        }
        return null;
    }

    private void writeDetailCache(DeviceDetailVO detail) {
        try {
            redisUtils.set(DEVICE_SLUG_PREFIX + detail.getSlug(), detail, CACHE_TTL_SECONDS, TimeUnit.SECONDS);
            redisUtils.set(DEVICE_ID_PREFIX + detail.getId(), detail, CACHE_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.warn("写入设备详情缓存失败: {}", ex.getMessage());
        }
    }

    private void evictSingleDeviceCache(Long id, String slug) {
        try {
            redisUtils.delete(DEVICE_ID_PREFIX + id);
            if (slug != null && !slug.isBlank()) {
                redisUtils.delete(DEVICE_SLUG_PREFIX + slug);
            }
        } catch (Exception ex) {
            log.warn("清理设备单条缓存失败: {}", ex.getMessage());
        }
    }

    private void evictSummaryCaches() {
        try {
            redisUtils.delete(DEVICE_STATS_KEY);
        } catch (Exception ex) {
            log.warn("清理品类统计缓存失败: {}", ex.getMessage());
        }
        brandService.evictBrandCache();
    }

    private void recordHeat(Long deviceId, String category) {
        if (deviceId == null) {
            return;
        }
        try {
            String member = String.valueOf(deviceId);
            redisUtils.zIncrBy(DEVICE_HOT_PREFIX + "all", member, 1.0);
            if (category != null && !category.isBlank()) {
                redisUtils.zIncrBy(DEVICE_HOT_PREFIX + category, member, 1.0);
            }
        } catch (Exception ex) {
            log.warn("更新热门榜 ZSet 失败: {}", ex.getMessage());
        }
    }

}
