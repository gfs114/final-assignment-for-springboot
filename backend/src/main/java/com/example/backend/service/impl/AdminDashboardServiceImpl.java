package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.entity.Article;
import com.example.backend.entity.Device;
import com.example.backend.service.AdminDashboardService;
import com.example.backend.service.ArticleService;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.CacheStatsVO;
import com.example.backend.vo.DashboardVO;
import com.example.backend.vo.RecentArticleVO;
import com.example.backend.vo.RecentDeviceVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 管理端概览业务实现，聚合核心统计指标、最近更新记录及 Redis 业务缓存巡检/清理。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminDashboardServiceImpl implements AdminDashboardService {

    private final DeviceService deviceService;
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
                listRecentArticles()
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
        long statsKeys = redisUtils.countByPattern("device:stats:*");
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
        deleted += redisUtils.deleteByPattern("brand:tree:*");
        return deleted;
    }

}
