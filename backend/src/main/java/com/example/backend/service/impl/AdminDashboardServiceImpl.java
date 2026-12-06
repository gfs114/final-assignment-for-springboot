package com.example.backend.service.impl;

import com.example.backend.service.AdminDashboardService;
import com.example.backend.service.ArticleService;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.CacheStatsVO;
import com.example.backend.vo.DashboardVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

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
                getCacheStats()
        );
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
