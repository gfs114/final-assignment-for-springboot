package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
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
import com.example.backend.entity.DeviceDetailSpecs;
import com.example.backend.entity.DeviceSku;
import com.example.backend.entity.User;
import com.example.backend.entity.UserFavorite;
import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.mapper.BrandMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.DeviceDetailSpecsMapper;
import com.example.backend.mapper.DeviceSkuMapper;
import com.example.backend.mapper.UserFavoriteMapper;
import com.example.backend.mapper.UserMapper;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.CategoryStatVO;
import com.example.backend.vo.CompareVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailSpecsVO;
import com.example.backend.vo.DeviceDetailVO;
import com.example.backend.vo.DeviceSpecSectionVO;
import com.example.backend.vo.DeviceSkuVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 设备核心业务实现，涵盖分页筛选、多机参数对比、SKU 报价同步、关联芯片双向精准匹配、
 * Redis 详情/统计/热度缓存管理以及后台事务级增删改操作。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceServiceImpl extends ServiceImpl<DeviceMapper, Device> implements DeviceService {

    private static final String DEVICE_SLUG_PREFIX = "device:slug:";
    private static final String DEVICE_ID_PREFIX = "device:id:";
    private static final String DEVICE_STATS_KEY = "device:stats:category";
    private static final String DEVICE_HOT_PREFIX = "device:hot:";
    private static final long CACHE_TTL_SECONDS = 3600L;
    private static final int BRIEF_SPECS_LIMIT = 4;
    private static final Set<String> MACHINE_CATEGORIES = Set.of("phones", "tablets", "laptops");
    private static final Set<String> CHIP_CATEGORIES = Set.of("mobile-socs", "cpus", "gpus");

    private final BrandMapper brandMapper;
    private final ArticleMapper articleMapper;
    private final DeviceSkuMapper deviceSkuMapper;
    private final UserFavoriteMapper userFavoriteMapper;
    private final UserMapper userMapper;
    private final BrandService brandService;
    private final RedisUtils redisUtils;
    private final DeviceDetailSpecsMapper deviceDetailSpecsMapper;
    private final ObjectMapper objectMapper;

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

        List<CategoryStatVO> result = queryCategoryStats();
        try {
            redisUtils.set(DEVICE_STATS_KEY, result, CACHE_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.warn("写入品类统计缓存失败: {}", ex.getMessage());
        }
        return result;
    }

    @Override
    public List<CategoryStatVO> queryCategoryStats() {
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
        return result;
    }

    @Override
    public PageVO<DeviceBriefVO> pageDevices(DevicePageQueryDTO query) {
        return pageDevicesInternal(query, false);
    }

    @Override
    public PageVO<DeviceBriefVO> searchDevicesForAi(DevicePageQueryDTO query) {
        return pageDevicesInternal(query, true);
    }

    private PageVO<DeviceBriefVO> pageDevicesInternal(DevicePageQueryDTO query, boolean includeSpecs) {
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
            String compactKw = kw.replaceAll("[\\s\\u3000]+", "");
            wrapper.and(q -> {
                q.like("name", kw)
                        .or().like("brand", kw)
                        .or().like("slug", kw)
                        .or().like("summary", kw);
                if (includeSpecs) {
                    q.or().apply("CAST(specs AS CHAR) LIKE CONCAT('%', {0}, '%')", kw);
                    if (!compactKw.isEmpty()) {
                        q.or().apply("REPLACE(REPLACE(name, ' ', ''), '　', '') LIKE CONCAT('%', {0}, '%')", compactKw);
                    }
                }
            });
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
            // 先按是否缺价分组，让暂无报价的机型在升序和降序下都排在最后。
            case "priceValue" -> wrapper.orderBy(true, true, "price_value IS NULL")
                    .orderBy(true, asc, "price_value")
                    .orderByDesc("id");
            case "id" -> wrapper.orderBy(true, asc, "id");
            default -> wrapper.orderBy(true, asc, "released").orderByDesc("id");
        }

        Page<Device> page = page(new Page<>(safePage, safeSize), wrapper);
        List<DeviceBriefVO> records = page.getRecords().stream().map(this::toBriefVO).toList();
        attachFavoriteStatus(records);
        return PageVO.of(page, records);
    }

    @Override
    public List<DeviceBriefVO> getHotDevices(String category, int limit) {
        return getHotDevicesWithSource(category, limit).stream()
                .map(HotDeviceItem::device)
                .toList();
    }

    @Override
    public List<HotDeviceItem> getHotDevicesWithSource(String category, int limit) {
        if (limit < 1 || limit > 20) {
            throw new BusinessException(400, "热门设备数量 limit 需在 1 到 20 之间");
        }
        String normalizedCategory = (category != null && !category.isBlank()) ? category.trim() : null;
        if (normalizedCategory != null) {
            SlugValidator.validateCategory(normalizedCategory);
        }
        String hotKey = DEVICE_HOT_PREFIX + (normalizedCategory != null ? normalizedCategory : "all");
        List<HotDeviceItem> result = new ArrayList<>();
        Set<Long> seenIds = new LinkedHashSet<>();

        try {
            // 榜单可能残留已删除或已转到其他品类的设备，多取一批候选再按原排名筛选。
            Map<String, Double> rawScores = redisUtils.zReverseRangeWithScores(hotKey, 0, (long) limit * 2 - 1);
            Map<Long, Double> validScores = new LinkedHashMap<>();
            for (Map.Entry<String, Double> entry : rawScores.entrySet()) {
                Double score = entry.getValue();
                if (score == null || score <= 0.0) {
                    continue;
                }
                try {
                    validScores.put(Long.parseLong(entry.getKey()), score);
                } catch (NumberFormatException ignored) {
                }
            }
            if (!validScores.isEmpty()) {
                List<Device> devices = listByIds(validScores.keySet());
                Map<Long, Device> map = new LinkedHashMap<>();
                for (Device d : devices) {
                    map.put(d.getId(), d);
                }
                for (Map.Entry<Long, Double> entry : validScores.entrySet()) {
                    Device d = map.get(entry.getKey());
                    if (d != null && (normalizedCategory == null || normalizedCategory.equals(d.getCategory()))) {
                        result.add(new HotDeviceItem(toBriefVO(d), Math.round(entry.getValue()), true));
                        seenIds.add(d.getId());
                        if (result.size() >= limit) {
                            break;
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("读取热门榜 ZSet 失败: {}", ex.getMessage());
        }

        // 热度数据不足或 Redis 暂不可用时，按发布时间补齐，并排除已经上榜的设备。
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
                result.add(new HotDeviceItem(toBriefVO(d), 0L, false));
            }
        }
        attachFavoriteStatus(result.stream().map(HotDeviceItem::device).toList());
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
        DeviceDetailVO detail = loadDetailByIdCached(id);
        recordHeat(detail.getId(), detail.getCategory());
        return detail;
    }

    private DeviceDetailVO loadDetailByIdCached(Long id) {
        String cacheKey = DEVICE_ID_PREFIX + id;
        DeviceDetailVO cached = readDetailCache(cacheKey);
        if (cached != null) {
            return cached;
        }
        Device device = getById(id);
        if (device == null) {
            throw new ResourceNotFoundException("设备", "id", id);
        }
        DeviceDetailVO detail = buildDetailVO(device);
        writeDetailCache(detail);
        return detail;
    }

    /**
     * 后台管理读取设备完整详情用于编辑回填，直接读取最新库数据且不累加前台热度。
     */
    @Override
    public DeviceDetailVO getAdminDetailById(Long id) {
        Device device = getById(id);
        if (device == null) {
            throw new ResourceNotFoundException("设备", "id", id);
        }
        return buildDetailVO(device);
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
        // 先在不计热度的前提下完成全部存在性与同品类校验，校验通过后再统一累加对比热度
        for (Long id : uniqueIds) {
            DeviceDetailVO detail = loadDetailByIdCached(id);
            if (category == null) {
                category = detail.getCategory();
            } else if (!category.equals(detail.getCategory())) {
                throw new BusinessException(400, "仅支持同品类设备对比");
            }
            if (detail.getSpecs() != null) {
                specKeys.addAll(detail.getSpecs().keySet());
            }
            // 对比页只需要核心摘要，使用浅拷贝剔除扩展规格，绝不修改缓存中的共享详情对象。
            devices.add(copyWithoutDetailSpecs(detail));
        }
        for (DeviceDetailVO detail : devices) {
            recordHeat(detail.getId(), detail.getCategory());
        }
        return new CompareVO(category, devices, new ArrayList<>(specKeys));
    }

    private DeviceDetailVO copyWithoutDetailSpecs(DeviceDetailVO source) {
        DeviceDetailVO copy = new DeviceDetailVO();
        BeanUtils.copyProperties(source, copy);
        copy.setDetailSpecs(null);
        return copy;
    }

    /**
     * 新增设备及多档 SKU 配置（同一事务），创建后清理所有关联详情与统计缓存以刷新同类推荐。
     */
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

        evictDeviceCachesAfterCommit();
        return buildDetailVO(device);
    }

    /**
     * 更新设备主信息与 SKU 报价（同一事务），自动按最低 SKU 价校准起步价，并清理全量详情缓存避免关联页残留旧数据。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DeviceDetailVO updateDevice(Long id, DeviceSaveDTO dto) {
        Device existing = baseMapper.lockActiveById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("设备", "id", id);
        }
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

        evictDeviceCachesAfterCommit();

        Device refreshed = getById(id);
        return buildDetailVO(refreshed);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDevice(Long id) {
        Device existing = baseMapper.lockActiveById(id);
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
        // 批量删除按主键顺序锁定设备，避免和收藏、文章绑定操作交错。
        List<Device> existing = list(new LambdaQueryWrapper<Device>().in(Device::getId, uniqueIds)
                .orderByAsc(Device::getId).last("FOR UPDATE"));
        if (existing.isEmpty()) {
            return 0;
        }
        deleteDeviceRecords(existing);
        return existing.size();
    }

    /**
     * 统一级联清理目标设备的 SKU、用户收藏、关联文章外键引用（置空 related_device_id）、逻辑删除主表记录并失效缓存与热门榜。
     */
    private void deleteDeviceRecords(List<Device> targets) {
        List<Long> targetIds = targets.stream().map(Device::getId).toList();
        deviceSkuMapper.delete(new LambdaQueryWrapper<DeviceSku>().in(DeviceSku::getDeviceId, targetIds));
        userFavoriteMapper.delete(new LambdaQueryWrapper<UserFavorite>().in(UserFavorite::getDeviceId, targetIds));
        articleMapper.update(null, new LambdaUpdateWrapper<Article>()
                .in(Article::getRelatedDeviceId, targetIds)
                .set(Article::getRelatedDeviceId, null));
        removeByIds(targetIds);
        redisUtils.afterCommit(() -> {
            evictDeviceCaches();
            removeFromHotLists(targets);
        });
    }

    private void removeFromHotLists(List<Device> targets) {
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
                StorageUrlNormalizer.normalize(device.getImage()),
                extractBriefSpecs(device.getSpecs()),
                null
        );
    }

    private Map<String, String> extractBriefSpecs(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return null;
        }
        Map<String, String> brief = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : specs.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            if (key != null && !key.isBlank() && val != null && !val.isBlank()) {
                brief.put(key, val);
                if (brief.size() >= BRIEF_SPECS_LIMIT) {
                    break;
                }
            }
        }
        return brief.isEmpty() ? null : brief;
    }

    /**
     * 为已登录用户批量回填设备列表项的 favorited 收藏标记，单次 IN 查询避免 N+1，
     * 且不在共享 Redis 详情缓存中写入用户态标记，防止跨账号污染。
     */
    private void attachFavoriteStatus(List<DeviceBriefVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Long userId = resolveCurrentUserIdOrNull();
        if (userId == null) {
            return;
        }
        List<Long> deviceIds = records.stream()
                .map(DeviceBriefVO::getId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (deviceIds.isEmpty()) {
            return;
        }
        Set<Long> favIds = new HashSet<>(userFavoriteMapper.selectList(
                        new LambdaQueryWrapper<UserFavorite>()
                                .select(UserFavorite::getDeviceId)
                                .eq(UserFavorite::getUserId, userId)
                                .in(UserFavorite::getDeviceId, deviceIds))
                .stream()
                .map(UserFavorite::getDeviceId)
                .toList());
        for (DeviceBriefVO item : records) {
            item.setFavorited(favIds.contains(item.getId()));
        }
    }

    private Long resolveCurrentUserIdOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return null;
        }
        String username = authentication.getName();
        if (username == null || username.isBlank()) {
            return null;
        }
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .select(User::getId)
                .eq(User::getUsername, username));
        return user != null ? user.getId() : null;
    }

    @Override
    public void evictDeviceDetailCacheById(Long id) {
        if (id == null) {
            return;
        }
        Device device = getById(id);
        if (device != null) {
            redisUtils.afterCommit(() -> evictSingleDeviceCache(id, device.getSlug()));
        } else {
            redisUtils.afterCommit(() -> evictSingleDeviceCache(id, null));
        }
    }

    private void applySaveDto(Device device, DeviceSaveDTO dto, String slug, String category, String name) {
        String brandName = dto.getBrand().trim();
        String released = dto.getReleased() != null ? dto.getReleased().trim() : "";
        String parentBrand = dto.getParentBrand() != null && !dto.getParentBrand().isBlank()
                ? dto.getParentBrand().trim() : null;
        String rootBrand = dto.getRootBrand() != null && !dto.getRootBrand().isBlank()
                ? dto.getRootBrand().trim() : null;
        // 共享锁与品牌改名、删除互斥，避免校验后引用已失效的品牌。
        Set<String> references = new LinkedHashSet<>();
        references.add(brandName);
        if (parentBrand != null) references.add(parentBrand);
        if (rootBrand != null) references.add(rootBrand);
        Map<String, Brand> known = new LinkedHashMap<>();
        for (Brand brand : brandMapper.selectList(new LambdaQueryWrapper<Brand>()
                .in(Brand::getName, references).orderByAsc(Brand::getId).last("FOR SHARE"))) {
            known.put(brand.getName(), brand);
        }
        for (String reference : references) {
            if (!known.containsKey(reference)) {
                throw new BusinessException(400, "品牌不存在，请先在品牌管理中添加：" + reference);
            }
        }
        if (parentBrand == null && rootBrand == null) {
            Brand brandEntity = known.get(brandName);
            if (brandEntity.appliesTo(released)) {
                parentBrand = brandEntity.getParentName();
                rootBrand = brandEntity.getRootName() != null && !brandEntity.getRootName().isBlank()
                        ? brandEntity.getRootName() : brandName;
            } else {
                parentBrand = null;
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
        device.setReleased(released);
        applyPrice(device, dto);
        device.setSummary(dto.getSummary() != null ? dto.getSummary().trim() : "");
        device.setSpecs(dto.getSpecs() != null ? new LinkedHashMap<>(dto.getSpecs()) : new LinkedHashMap<>());
        device.setImage(dto.getImage() != null ? dto.getImage().trim() : "");
        device.setSource(dto.getSource() != null && !dto.getSource().isBlank() ? dto.getSource().trim() : "admin");
    }

    // 未传 skus 表示保留原配置，空数组才表示移除。最低价始终来自最终保留的配置。
    private void applyPrice(Device device, DeviceSaveDTO dto) {
        List<BigDecimal> prices = List.of();
        if (dto.getSkus() != null) {
            prices = dto.getSkus().stream().filter(Objects::nonNull)
                    .map(DeviceSkuSaveDTO::getPriceValue).filter(Objects::nonNull).toList();
        } else if (device.getId() != null) {
            prices = deviceSkuMapper.selectList(new LambdaQueryWrapper<DeviceSku>()
                    .select(DeviceSku::getPriceValue).eq(DeviceSku::getDeviceId, device.getId())
                    .isNotNull(DeviceSku::getPriceValue)).stream().map(DeviceSku::getPriceValue).toList();
        }
        BigDecimal value = dto.getPriceValue();
        String text = trimOrEmpty(dto.getPrice());
        if (!prices.isEmpty()) {
            value = prices.stream().min(BigDecimal::compareTo).orElseThrow();
            text = "¥" + formatPriceDecimal(value) + (prices.size() > 1 ? " 起" : "");
        } else {
            // 只改数值时旧文案随之失效；允许保留用户另填的非数值说明。
            boolean unchangedText = text.equals(device.getPrice());
            boolean changedValue = value == null ? device.getPriceValue() != null
                    : device.getPriceValue() == null || value.compareTo(device.getPriceValue()) != 0;
            if (changedValue && unchangedText) text = "";
            if (value != null && (text.isEmpty() || "暂无报价".equals(text)
                    || text.matches("[¥￥]?[0-9,.]+元?( *起)?"))) {
                text = "¥" + formatPriceDecimal(value) + (text.endsWith("起") ? " 起" : "");
            }
        }
        device.setPrice(text.isEmpty() ? "暂无报价" : text);
        device.setPriceValue(value);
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
        vo.setDetailSpecs(findDeviceDetailSpecs(device.getId()));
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

    /**
     * 按设备主键加载分组完整规格并解析为强类型 VO；未收录或 JSON 异常时安全降级为 null，
     * 保证扩展数据故障不影响核心设备详情展示。
     */
    private DeviceDetailSpecsVO findDeviceDetailSpecs(Long deviceId) {
        if (deviceId == null) {
            return null;
        }
        DeviceDetailSpecs row;
        try {
            row = deviceDetailSpecsMapper.selectById(deviceId);
        } catch (Exception ex) {
            log.warn("查询设备详细规格失败 deviceId={}: {}", deviceId, ex.getMessage());
            return null;
        }
        if (row == null || row.getSections() == null || row.getSections().isBlank()) {
            return null;
        }
        try {
            List<DeviceSpecSectionVO> sections = objectMapper.readValue(
                    row.getSections(), new TypeReference<List<DeviceSpecSectionVO>>() {
                    });
            if (sections == null || sections.isEmpty()) {
                return null;
            }
            return new DeviceDetailSpecsVO(row.getSourceType(), row.getSourceLabel(), row.getSourceUrl(), sections);
        } catch (Exception ex) {
            log.warn("解析设备详细规格失败 deviceId={}: {}", deviceId, ex.getMessage());
            return null;
        }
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
            if (label.length() > 160) {
                throw new BusinessException(400, "配置标签不能超过 160 个字符");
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

    /**
     * 依据整机规格中的处理器/显卡文本匹配芯片型号，采用词界匹配 + 最长区间覆盖消歧，
     * 避免 Apple A18 Pro 误关联 Apple A18、Google Tensor G3 误关联 Google Tensor。
     */
    private List<DeviceBriefVO> findRelatedChips(Device device) {
        if (!MACHINE_CATEGORIES.contains(device.getCategory()) || device.getSpecs() == null || device.getSpecs().isEmpty()) {
            return new ArrayList<>();
        }
        String chipText = extractChipSpecText(device.getSpecs());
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
        List<Device> matched = matchChipsInSpecText(chipText, candidates);
        List<DeviceBriefVO> result = new ArrayList<>();
        for (Device chip : matched) {
            result.add(toBriefVO(chip));
            if (result.size() >= 6) {
                break;
            }
        }
        return result;
    }

    /**
     * 芯片详情页反查搭载整机：先用 SQL LIKE 粗筛，再复用同口径芯片匹配算法过滤掉仅共享前缀的整机。
     */
    private List<DeviceBriefVO> findRelatedDevices(Device device) {
        if (!CHIP_CATEGORIES.contains(device.getCategory()) || device.getName() == null || device.getName().isBlank()) {
            return new ArrayList<>();
        }
        String keyword = stripBrandPrefix(device.getName(), device.getBrand());
        if (keyword.length() < 3) {
            keyword = device.getName();
        }
        List<Device> candidates = list(new LambdaQueryWrapper<Device>()
                .in(Device::getCategory, MACHINE_CATEGORIES)
                .apply("REPLACE(CAST(specs AS CHAR), ' ', '') LIKE CONCAT('%', {0}, '%')", keyword.replace(" ", ""))
                .orderByDesc(Device::getReleased)
                .orderByDesc(Device::getId)
                .last("LIMIT 120"));
        if (candidates.isEmpty()) {
            return new ArrayList<>();
        }
        List<Device> peerChips = list(new LambdaQueryWrapper<Device>()
                .select(Device::getId, Device::getCategory, Device::getBrand, Device::getName)
                .eq(Device::getCategory, device.getCategory()));
        List<DeviceBriefVO> result = new ArrayList<>();
        for (Device machine : candidates) {
            String chipText = extractChipSpecText(machine.getSpecs());
            if (chipText.isEmpty()) {
                continue;
            }
            List<Device> matchedChips = matchChipsInSpecText(chipText, peerChips);
            boolean hit = matchedChips.stream().anyMatch(c -> device.getId().equals(c.getId()));
            if (hit) {
                result.add(toBriefVO(machine));
                if (result.size() >= 12) {
                    break;
                }
            }
        }
        return result;
    }

    private String extractChipSpecText(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        StringBuilder chipTextBuilder = new StringBuilder();
        for (Map.Entry<String, String> entry : specs.entrySet()) {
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
        return normalizeMatchText(chipTextBuilder.toString());
    }

    private List<Device> matchChipsInSpecText(String normalizedSpecText, List<Device> candidates) {
        record ChipSpan(Device chip, int start, int end, int nameLen) {}

        List<ChipSpan> hits = new ArrayList<>();
        for (Device chip : candidates) {
            if (chip.getName() == null || chip.getName().isBlank()) {
                continue;
            }
            String fullName = normalizeMatchText(chip.getName());
            int[] span = findTokenBoundarySpan(normalizedSpecText, fullName);
            if (span == null) {
                String shortName = normalizeMatchText(stripBrandPrefix(chip.getName(), chip.getBrand()));
                if (shortName.length() >= 4) {
                    span = findTokenBoundarySpan(normalizedSpecText, shortName);
                }
            }
            if (span != null) {
                hits.add(new ChipSpan(chip, span[0], span[1], fullName.length()));
            }
        }
        hits.sort(Comparator.comparingInt((ChipSpan s) -> s.end() - s.start()).reversed()
                .thenComparing(Comparator.comparingInt(ChipSpan::nameLen).reversed()));

        List<int[]> acceptedSpans = new ArrayList<>();
        List<Device> selected = new ArrayList<>();
        for (ChipSpan hit : hits) {
            boolean overlaps = false;
            for (int[] used : acceptedSpans) {
                if (hit.start() < used[1] && hit.end() > used[0]) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) {
                acceptedSpans.add(new int[]{hit.start(), hit.end()});
                selected.add(hit.chip());
            }
        }
        return selected;
    }

    private String normalizeMatchText(String text) {
        if (text == null) {
            return "";
        }
        return text.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private int[] findTokenBoundarySpan(String haystack, String needle) {
        // 允许“骁龙8+ Gen1”等不一致的分词，但保留原文坐标用于词界检查与长型号消歧。
        String compact = needle.replace(" ", "");
        if (compact.isEmpty()) {
            return null;
        }
        for (int start = haystack.indexOf(compact.charAt(0)); start >= 0;
             start = haystack.indexOf(compact.charAt(0), start + 1)) {
            if (start > 0 && isAsciiAlphaNum(haystack.charAt(start - 1)) && isAsciiAlphaNum(compact.charAt(0))) {
                continue;
            }
            int end = start;
            int matched = 0;
            while (end < haystack.length() && matched < compact.length()) {
                char current = haystack.charAt(end);
                if (current != ' ') {
                    if (current != compact.charAt(matched)) break;
                    matched++;
                }
                end++;
            }
            if (matched == compact.length() && (end == haystack.length()
                    || !isAsciiAlphaNum(haystack.charAt(end)) || !isAsciiAlphaNum(compact.charAt(matched - 1)))) {
                return new int[]{start, end};
            }
        }
        return null;
    }

    private boolean isAsciiAlphaNum(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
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

    /**
     * 设备增删改后清理所有已缓存的设备详情，确保其他详情页的同类推荐与关联芯片/整机同步刷新。
     */
    @Override
    public void evictDeviceCachesAfterCommit() {
        redisUtils.afterCommit(this::evictDeviceCaches);
    }

    private void evictDeviceCaches() {
        evictSummaryCaches();
        try {
            redisUtils.deleteByPattern(DEVICE_ID_PREFIX + "*");
            redisUtils.deleteByPattern(DEVICE_SLUG_PREFIX + "*");
        } catch (Exception ex) {
            log.warn("清理设备全量详情缓存失败: {}", ex.getMessage());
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

    @Override
    public void adjustHeatAfterCommit(Long deviceId, String category, double delta) {
        if (deviceId == null || delta == 0.0) {
            return;
        }
        redisUtils.afterCommit(() -> adjustHeat(deviceId, category, delta));
    }

    private void recordHeat(Long deviceId, String category) {
        adjustHeat(deviceId, category, 1.0);
    }

    /** 更新全站与品类热度 ZSet；扣分时跳过缺失成员并在分值归零或为负时移除，防止历史收藏或缓存重建后出现负分。 */
    private void adjustHeat(Long deviceId, String category, double delta) {
        if (deviceId == null || delta == 0.0) {
            return;
        }
        try {
            String member = String.valueOf(deviceId);
            applyHeatDelta(DEVICE_HOT_PREFIX + "all", member, delta);
            if (category != null && !category.isBlank()) {
                applyHeatDelta(DEVICE_HOT_PREFIX + category, member, delta);
            }
        } catch (Exception ex) {
            log.warn("更新热门榜 ZSet 失败: {}", ex.getMessage());
        }
    }

    private void applyHeatDelta(String key, String member, double delta) {
        if (delta > 0.0) {
            redisUtils.zIncrBy(key, member, delta);
            return;
        }
        Double currentScore = redisUtils.zScore(key, member);
        if (currentScore == null) {
            return;
        }
        if (currentScore + delta <= 0.0) {
            redisUtils.zRemove(key, member);
            return;
        }
        Double updatedScore = redisUtils.zIncrBy(key, member, delta);
        if (updatedScore != null && updatedScore <= 0.0) {
            redisUtils.zRemove(key, member);
        }
    }

}
