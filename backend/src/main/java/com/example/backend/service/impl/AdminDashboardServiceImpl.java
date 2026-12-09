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
import org.springframework.stereotype.Service;

import java.util.List;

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
        return new DashboardVO(
                deviceService.count(),
                brandService.count(),
                userService.count(),
                articleService.count(),
                deviceService.getCategoryStats(),
                getCacheStats(),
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

    @Override
    public long flushBusinessCache() {
        long deleted = 0L;
        deleted += redisUtils.deleteByPattern("device:*");
        deleted += redisUtils.deleteByPattern("brand:*");
        return deleted;
    }

}
