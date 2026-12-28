package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.common.SlugValidator;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.entity.Article;
import com.example.backend.entity.Device;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.service.AdminDashboardService;
import com.example.backend.service.ArticleService;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.CacheStatsVO;
import com.example.backend.vo.DashboardVO;
import com.example.backend.vo.HotDeviceVO;
import com.example.backend.vo.HotRankingVO;
import com.example.backend.vo.PriceBucketVO;
import com.example.backend.vo.PriceDistributionVO;
import com.example.backend.vo.RecentArticleVO;
import com.example.backend.vo.RecentDeviceVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端概览业务实现，聚合核心统计指标、真实热度榜、分类价格分布、最近更新记录及 Redis 业务缓存巡检/清理。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminDashboardServiceImpl implements AdminDashboardService {

    private static final String DEVICE_HOT_PREFIX = "device:hot:";
    private static final String DEFAULT_PRICE_CATEGORY = "phones";
    private static final int DEFAULT_HOT_LIMIT = 10;

    /** 半开价格区间定义 [min, max)，按各品类真实价位段配置。 */
    private record PriceBand(String label, Long min, Long max) {
        boolean matches(BigDecimal price) {
            if (min != null && price.compareTo(BigDecimal.valueOf(min)) < 0) {
                return false;
            }
            return max == null || price.compareTo(BigDecimal.valueOf(max)) < 0;
        }
    }

    private static final List<PriceBand> DEFAULT_BANDS = List.of(
            new PriceBand("1500以下", null, 1500L),
            new PriceBand("1500-2999", 1500L, 3000L),
            new PriceBand("3000-4999", 3000L, 5000L),
            new PriceBand("5000及以上", 5000L, null)
    );

    private static final Map<String, List<PriceBand>> CATEGORY_PRICE_BANDS = Map.of(
            "phones", List.of(
                    new PriceBand("2000以下", null, 2000L),
                    new PriceBand("2000-3999", 2000L, 4000L),
                    new PriceBand("4000-5999", 4000L, 6000L),
                    new PriceBand("6000-7999", 6000L, 8000L),
                    new PriceBand("8000及以上", 8000L, null)
            ),
            "tablets", List.of(
                    new PriceBand("1500以下", null, 1500L),
                    new PriceBand("1500-2999", 1500L, 3000L),
                    new PriceBand("3000-4999", 3000L, 5000L),
                    new PriceBand("5000-7999", 5000L, 8000L),
                    new PriceBand("8000及以上", 8000L, null)
            ),
            "laptops", List.of(
                    new PriceBand("5000以下", null, 5000L),
                    new PriceBand("5000-7999", 5000L, 8000L),
                    new PriceBand("8000-11999", 8000L, 12000L),
                    new PriceBand("12000-19999", 12000L, 20000L),
                    new PriceBand("20000及以上", 20000L, null)
            ),
            "headphones", List.of(
                    new PriceBand("500以下", null, 500L),
                    new PriceBand("500-999", 500L, 1000L),
                    new PriceBand("1000-1999", 1000L, 2000L),
                    new PriceBand("2000-3999", 2000L, 4000L),
                    new PriceBand("4000及以上", 4000L, null)
            ),
            "cpus", List.of(
                    new PriceBand("1500以下", null, 1500L),
                    new PriceBand("1500-2499", 1500L, 2500L),
                    new PriceBand("2500-3999", 2500L, 4000L),
                    new PriceBand("4000及以上", 4000L, null)
            ),
            "gpus", List.of(
                    new PriceBand("2000以下", null, 2000L),
                    new PriceBand("2000-3999", 2000L, 4000L),
                    new PriceBand("4000-6999", 4000L, 7000L),
                    new PriceBand("7000及以上", 7000L, null)
            ),
            "mobile-socs", DEFAULT_BANDS
    );

    private final DeviceService deviceService;
    private final DeviceMapper deviceMapper;
    private final BrandService brandService;
    private final UserService userService;
    private final ArticleService articleService;
    private final RedisUtils redisUtils;

    @Override
    public DashboardVO getDashboard() {
        // 缓存统计失败不影响业务数据；直接查库避免在 Redis 故障时反复等待超时。
        CacheStatsVO cacheStats = null;
        try {
            cacheStats = getCacheStats();
        } catch (DataAccessException ex) {
            log.warn("Redis 缓存统计暂不可用: {}", ex.getMessage());
        }
        return new DashboardVO(
                deviceService.count(),
                brandService.count(),
                userService.count(),
                articleService.count(),
                deviceService.queryCategoryStats(),
                cacheStats,
                listRecentDevices(),
                listRecentArticles(),
                getHotRanking("all", DEFAULT_HOT_LIMIT),
                getPriceDistribution(DEFAULT_PRICE_CATEGORY)
        );
    }

    /**
     * 仅统计 Redis ZSet 中实际存在正数分值的有效设备，不按发布日期补齐，避免将新发布设备误标为热门设备。
     */
    @Override
    public HotRankingVO getHotRanking(String category, int limit) {
        if (limit < 1 || limit > 20) {
            throw new BusinessException(400, "热门设备数量 limit 需在 1 到 20 之间");
        }
        String keyCategory = (category == null || category.isBlank()) ? "all" : category.trim();
        String filterCategory = "all".equals(keyCategory) ? null : keyCategory;
        if (filterCategory != null) {
            SlugValidator.validateCategory(filterCategory);
        }

        String hotKey = DEVICE_HOT_PREFIX + keyCategory;
        Map<String, Double> rawScores;
        try {
            // 榜单可能残留已下架或变更品类的成员，多取候选后再按原分值顺序过滤。
            rawScores = redisUtils.zReverseRangeWithScores(hotKey, 0, Math.max((long) limit * 3L - 1L, 29L));
        } catch (Exception ex) {
            log.warn("读取后台真实热度榜失败: {}", ex.getMessage());
            return new HotRankingVO(keyCategory, false, List.of());
        }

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
        if (validScores.isEmpty()) {
            return new HotRankingVO(keyCategory, true, List.of());
        }

        List<Device> devices = deviceService.listByIds(validScores.keySet());
        Map<Long, Device> deviceMap = new LinkedHashMap<>();
        for (Device device : devices) {
            deviceMap.put(device.getId(), device);
        }

        List<HotDeviceVO> items = new ArrayList<>();
        for (Map.Entry<Long, Double> entry : validScores.entrySet()) {
            Device device = deviceMap.get(entry.getKey());
            if (device == null) {
                continue;
            }
            if (filterCategory != null && !filterCategory.equals(device.getCategory())) {
                continue;
            }
            items.add(new HotDeviceVO(
                    device.getId(),
                    device.getSlug(),
                    device.getName(),
                    device.getBrand(),
                    device.getCategory(),
                    device.getPrice(),
                    StorageUrlNormalizer.normalize(device.getImage()),
                    Math.round(entry.getValue())
            ));
            if (items.size() >= limit) {
                break;
            }
        }
        return new HotRankingVO(keyCategory, true, items);
    }

    /**
     * 按品类对应价位段聚合 price_value，自动排除逻辑删除设备，并将无报价设备单独统计。
     */
    @Override
    public PriceDistributionVO getPriceDistribution(String category) {
        String normalized = (category == null || category.isBlank()) ? DEFAULT_PRICE_CATEGORY : category.trim();
        SlugValidator.validateCategory(normalized);

        List<BigDecimal> prices = deviceMapper.selectPriceValuesByCategory(normalized);
        long unpricedCount = deviceMapper.countUnpricedByCategory(normalized);
        List<PriceBand> bands = CATEGORY_PRICE_BANDS.getOrDefault(normalized, DEFAULT_BANDS);
        long[] counts = new long[bands.size()];
        for (BigDecimal price : prices) {
            if (price == null) {
                continue;
            }
            for (int i = 0; i < bands.size(); i++) {
                if (bands.get(i).matches(price)) {
                    counts[i]++;
                    break;
                }
            }
        }

        List<PriceBucketVO> buckets = new ArrayList<>(bands.size());
        for (int i = 0; i < bands.size(); i++) {
            PriceBand band = bands.get(i);
            buckets.add(new PriceBucketVO(band.label(), band.min(), band.max(), counts[i]));
        }
        long pricedCount = prices.size();
        return new PriceDistributionVO(
                normalized,
                SlugValidator.categoryLabel(normalized),
                pricedCount + unpricedCount,
                pricedCount,
                unpricedCount,
                buckets
        );
    }

    private List<RecentDeviceVO> listRecentDevices() {
        LambdaQueryWrapper<Device> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(Device::getId, Device::getName, Device::getBrand, Device::getImage,
                        Device::getUpdatedAt, Device::getCreatedAt)
                .orderByDesc(Device::getUpdatedAt)
                .orderByDesc(Device::getId);
        Page<Device> page = deviceService.page(new Page<>(1, 5, false), wrapper);
        return page.getRecords().stream()
                .map(device -> new RecentDeviceVO(
                        device.getId(),
                        device.getName(),
                        device.getBrand(),
                        StorageUrlNormalizer.normalize(device.getImage()),
                        device.getUpdatedAt() != null ? device.getUpdatedAt() : device.getCreatedAt()
                ))
                .toList();
    }

    private List<RecentArticleVO> listRecentArticles() {
        LambdaQueryWrapper<Article> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(Article::getId, Article::getTitle, Article::getStatus,
                        Article::getUpdatedAt, Article::getCreatedAt)
                .orderByDesc(Article::getUpdatedAt)
                .orderByDesc(Article::getId);
        Page<Article> page = articleService.page(new Page<>(1, 5, false), wrapper);
        return page.getRecords().stream()
                .map(article -> new RecentArticleVO(
                        article.getId(),
                        article.getTitle(),
                        article.getStatus(),
                        article.getUpdatedAt() != null ? article.getUpdatedAt() : article.getCreatedAt()
                ))
                .toList();
    }

    @Override
    public CacheStatsVO getCacheStats() {
        long deviceKeys = redisUtils.countByPattern("device:slug:*") + redisUtils.countByPattern("device:id:*");
        long brandKeys = redisUtils.countByPattern("brand:tree:*");
        long statsKeys = redisUtils.countByPattern("device:stats:*") + redisUtils.countByPattern("chip:graph:*");
        long hotKeys = redisUtils.countByPattern("device:hot:*");
        long totalKeys = deviceKeys + brandKeys + statsKeys + hotKeys;
        return new CacheStatsVO(totalKeys, deviceKeys, brandKeys, statsKeys, hotKeys);
    }

    /**
     * 清理可重建的读缓存（设备详情、品类统计、品牌树），保留 device:hot:* 累计热度榜避免历史热度丢失。
     */
    @Override
    public long flushBusinessCache() {
        long deleted = 0L;
        deleted += redisUtils.deleteByPattern("device:slug:*");
        deleted += redisUtils.deleteByPattern("device:id:*");
        deleted += redisUtils.deleteByPattern("device:stats:*");
        deleted += redisUtils.deleteByPattern("chip:graph:*");
        deleted += redisUtils.deleteByPattern("brand:tree:*");
        return deleted;
    }

}
