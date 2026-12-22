package com.example.backend;

import com.example.backend.service.AdminDashboardService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.DashboardVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class DashboardFallbackIntegrationTest {

    @Autowired
    private AdminDashboardService dashboardService;

    @MockitoBean
    private RedisUtils redisUtils;

    @Test
    void databaseStatisticsRemainAvailableDuringRedisFailure() {
        // 仅模拟 Redis 断开，概览、分类价格分布与分组统计仍须从测试库读取真实数据。
        when(redisUtils.countByPattern(anyString())).thenThrow(new RedisConnectionFailureException("测试连接中断"));
        when(redisUtils.zReverseRangeWithScores(anyString(), anyLong(), anyLong()))
                .thenThrow(new RedisConnectionFailureException("测试连接中断"));
        DashboardVO dashboard = dashboardService.getDashboard();
        assertNull(dashboard.getCacheStats());
        assertNotNull(dashboard.getHotRanking());
        assertFalse(dashboard.getHotRanking().isAvailable());
        assertTrue(dashboard.getHotRanking().getItems().isEmpty());
        assertNotNull(dashboard.getPriceDistribution());
        assertTrue(dashboard.getPriceDistribution().getTotalCount() > 0);
        assertTrue(dashboard.getTotalDevices() > 0);
        assertFalse(dashboard.getRecentDevices().isEmpty());
        assertEquals(dashboard.getTotalDevices().longValue(),
                dashboard.getCategoryStats().stream().mapToLong(item -> item.getCount()).sum());
    }
}
