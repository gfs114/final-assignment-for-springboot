package com.example.backend;

import com.example.backend.dto.DeviceSaveDTO;
import com.example.backend.entity.Brand;
import com.example.backend.entity.Device;
import com.example.backend.entity.User;
import com.example.backend.entity.UserFavorite;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.mapper.BrandMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.DeviceDetailSpecsMapper;
import com.example.backend.mapper.DeviceSkuMapper;
import com.example.backend.mapper.UserFavoriteMapper;
import com.example.backend.mapper.UserMapper;
import com.example.backend.service.ArticleService;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.service.impl.AdminDashboardServiceImpl;
import com.example.backend.service.impl.DeviceServiceImpl;
import com.example.backend.service.impl.FavoriteServiceImpl;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.HotRankingVO;
import com.example.backend.vo.PriceDistributionVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 纯单元测试：在不依赖外部数据库与 Redis 进程的环境下验证收藏热度防刷/防负分、真实热度 Top 10 过滤与品类价格分桶边界。
 */
@ExtendWith(MockitoExtension.class)
class AdminAnalyticsAndFavoriteHeatUnitTest {

    @Mock private DeviceService deviceService;
    @Mock private DeviceMapper deviceMapper;
    @Mock private BrandService brandService;
    @Mock private UserService userService;
    @Mock private ArticleService articleService;
    @Mock private RedisUtils redisUtils;
    @Mock private UserFavoriteMapper userFavoriteMapper;
    @Mock private BrandMapper brandMapper;
    @Mock private ArticleMapper articleMapper;
    @Mock private DeviceSkuMapper deviceSkuMapper;
    @Mock private DeviceDetailSpecsMapper deviceDetailSpecsMapper;
    @Mock private UserMapper userMapper;

    private AdminDashboardServiceImpl dashboardService;
    private DeviceServiceImpl realDeviceService;
    private FavoriteServiceImpl favoriteService;

    @BeforeEach
    void setUp() {
        dashboardService = new AdminDashboardServiceImpl(
                deviceService, deviceMapper, brandService, userService, articleService, redisUtils
        );
        realDeviceService = new DeviceServiceImpl(
                brandMapper, articleMapper, deviceSkuMapper, userFavoriteMapper, userMapper, brandService, redisUtils,
                deviceDetailSpecsMapper, new ObjectMapper()
        );
        favoriteService = new FavoriteServiceImpl(userService, deviceMapper, deviceService);
        ReflectionTestUtils.setField(favoriteService, "baseMapper", userFavoriteMapper);
    }

    @Test
    void deviceEditLocksBrandsBeforeDeviceAndStopsOnConflict() {
        ReflectionTestUtils.setField(realDeviceService, "baseMapper", deviceMapper);
        Brand brand = new Brand();
        brand.setName("Apple");
        Device phone = new Device();
        phone.setEditVersion(2L);
        DeviceSaveDTO dto = new DeviceSaveDTO();
        dto.setBrand("Apple");
        dto.setName("Phone");
        dto.setCategory("phones");
        dto.setSlug("edit-lock-order");
        dto.setEditVersion(1L);
        when(brandMapper.selectList(any())).thenReturn(List.of(brand));
        when(deviceMapper.lockActiveById(101L)).thenReturn(phone);
        BusinessException error = assertThrows(BusinessException.class,
                () -> realDeviceService.updateDevice(101L, dto));
        assertEquals(409, error.getErrorCode());
        var order = inOrder(brandMapper, deviceMapper);
        order.verify(brandMapper).selectList(any());
        order.verify(deviceMapper).lockActiveById(101L);
        verifyNoInteractions(deviceSkuMapper);
    }

    @Test
    void favoriteServiceAdjustsHeatOnlyOnActualInsertOrDelete() {
        User current = new User();
        current.setId(7L);
        Device phone = new Device();
        phone.setId(101L);
        phone.setCategory("phones");

        when(userService.getCurrentUser()).thenReturn(current);
        when(deviceMapper.lockActiveById(101L)).thenReturn(phone);

        // 首次收藏成功 -> 锁定设备 + 锁定版本行 + 当前读 + 递增持久化版本 + 热度 +3
        when(userFavoriteMapper.lockVersionForUpdate(7L, 101L)).thenReturn(0L);
        when(userFavoriteMapper.lockExistingForUpdate(7L, 101L)).thenReturn(null);
        when(userFavoriteMapper.insert(any(UserFavorite.class))).thenReturn(1);
        favoriteService.addFavorite(101L);
        verify(deviceService).syncFavoriteHeatAfterCommit(101L, "phones", 7L, 1L, true);
        verify(userFavoriteMapper).incrementVersion(7L, 101L);

        // 重复收藏（当前读已存在） -> 不加分、不递增版本
        reset(deviceService);
        UserFavorite existing = new UserFavorite();
        existing.setId(501L);
        existing.setUserId(7L);
        existing.setDeviceId(101L);
        when(userFavoriteMapper.lockVersionForUpdate(7L, 101L)).thenReturn(1L);
        when(userFavoriteMapper.lockExistingForUpdate(7L, 101L)).thenReturn(existing);
        favoriteService.addFavorite(101L);
        verify(deviceService, never()).syncFavoriteHeatAfterCommit(anyLong(), anyString(), anyLong(), anyLong(), anyBoolean());

        // 并发唯一键冲突 -> 不加分
        when(userFavoriteMapper.lockExistingForUpdate(7L, 101L)).thenReturn(null, existing);
        when(userFavoriteMapper.insert(any(UserFavorite.class))).thenThrow(new DuplicateKeyException("dup"));
        favoriteService.addFavorite(101L);
        verify(deviceService, never()).syncFavoriteHeatAfterCommit(anyLong(), anyString(), anyLong(), anyLong(), anyBoolean());

        // 普通取消不存在的收藏（统一先锁设备行）与条件撤销冲突 -> 均不扣分
        when(deviceMapper.lockAnyById(101L)).thenReturn(phone);
        when(userFavoriteMapper.lockExistingForUpdate(7L, 101L)).thenReturn(null);
        favoriteService.removeFavorite(101L);
        verify(deviceMapper).lockAnyById(101L);
        verify(deviceService, never()).syncFavoriteHeatAfterCommit(anyLong(), anyString(), anyLong(), anyLong(), anyBoolean());

        when(userFavoriteMapper.lockExistingForUpdate(7L, 101L)).thenReturn(existing);
        var conflict = favoriteService.removeFavorite(101L, 500L);
        assertTrue(conflict.conflict());
        verify(deviceService, never()).syncFavoriteHeatAfterCommit(anyLong(), anyString(), anyLong(), anyLong(), anyBoolean());

        // 实际删除一条收藏 -> 递增持久化版本 + 热度 -3
        when(userFavoriteMapper.delete(any())).thenReturn(1);
        favoriteService.removeFavorite(101L);
        verify(deviceService).syncFavoriteHeatAfterCommit(101L, "phones", 7L, 2L, false);
    }

    @Test
    void deviceHeatAdjustsBothRankingsInOneScriptAfterCommit() {
        realDeviceService.syncFavoriteHeatAfterCommit(201L, "phones", 7L, 2L, false);
        var callback = org.mockito.ArgumentCaptor.forClass(Runnable.class);
        verify(redisUtils).afterCommit(callback.capture());
        verifyNoMoreInteractions(redisUtils);
        callback.getValue().run();
        verify(redisUtils).execute(any(), eq(List.of("device:heat-state:201:versions", "device:hot:all",
                        "device:heat-state:201:all", "device:hot:phones", "device:heat-state:201:phones")),
                eq("201"), eq("7"), eq("0000000000000000002"), eq(0));
        verifyNoMoreInteractions(redisUtils);
    }

    @Test
    void hotRankingReturnsRealScoresOnlyAndHandlesRedisFailure() {
        Map<String, Double> scores = new LinkedHashMap<>();
        scores.put("10", 25.0);   // 有效手机
        scores.put("11", 20.0);   // 已删除设备（listByIds 不返回）
        scores.put("12", 18.0);   // 跨品类残留（平板）
        scores.put("13", 12.0);   // 有效手机
        scores.put("14", 0.0);    // 0 分应被过滤

        Device d10 = new Device();
        d10.setId(10L);
        d10.setSlug("phone-a");
        d10.setName("Phone A");
        d10.setBrand("Apple");
        d10.setCategory("phones");
        d10.setPrice("¥5999 起");
        d10.setImage("images/phones/a.jpg");

        Device d12 = new Device();
        d12.setId(12L);
        d12.setSlug("pad-b");
        d12.setName("Pad B");
        d12.setBrand("Apple");
        d12.setCategory("tablets");

        Device d13 = new Device();
        d13.setId(13L);
        d13.setSlug("phone-c");
        d13.setName("Phone C");
        d13.setBrand("华为");
        d13.setCategory("phones");

        when(redisUtils.zReverseRangeWithScores("device:hot:phones", 0, 29)).thenReturn(scores);
        when(deviceService.listByIds(anyCollection())).thenReturn(List.of(d13, d12, d10));

        HotRankingVO ranking = dashboardService.getHotRanking("phones", 10);
        assertTrue(ranking.isAvailable());
        assertEquals("phones", ranking.getCategory());
        assertEquals(2, ranking.getItems().size());
        assertEquals(10L, ranking.getItems().get(0).getId());
        assertEquals(25L, ranking.getItems().get(0).getHeatScore());
        assertEquals("/images/phones/a.jpg", ranking.getItems().get(0).getImage());
        assertEquals(13L, ranking.getItems().get(1).getId());
        assertEquals(12L, ranking.getItems().get(1).getHeatScore());

        // Redis 为空时诚实返回空列表，不按发布时间补齐
        when(redisUtils.zReverseRangeWithScores("device:hot:gpus", 0, 29)).thenReturn(Map.of());
        HotRankingVO emptyRanking = dashboardService.getHotRanking("gpus", 10);
        assertTrue(emptyRanking.isAvailable());
        assertTrue(emptyRanking.getItems().isEmpty());

        // Redis 故障时降级为 available=false
        when(redisUtils.zReverseRangeWithScores("device:hot:all", 0, 29))
                .thenThrow(new RedisConnectionFailureException("down"));
        HotRankingVO failedRanking = dashboardService.getHotRanking("all", 10);
        assertFalse(failedRanking.isAvailable());
        assertTrue(failedRanking.getItems().isEmpty());

        assertThrows(BusinessException.class, () -> dashboardService.getHotRanking("unknown", 10));
        assertThrows(BusinessException.class, () -> dashboardService.getHotRanking("all", 0));
        assertThrows(BusinessException.class, () -> dashboardService.getHotRanking("all", 21));
    }

    @Test
    void priceDistributionHandlesBoundariesUnpricedAndCategoryBands() {
        when(deviceMapper.selectPriceValuesByCategory("phones")).thenReturn(List.of(
                new BigDecimal("1999.99"),
                new BigDecimal("2000.00"),
                new BigDecimal("3999.00"),
                new BigDecimal("4000.00"),
                new BigDecimal("6000.00"),
                new BigDecimal("8000.00"),
                new BigDecimal("19999.00")
        ));
        when(deviceMapper.countUnpricedByCategory("phones")).thenReturn(2L);

        PriceDistributionVO phones = dashboardService.getPriceDistribution("phones");
        assertEquals("phones", phones.getCategory());
        assertEquals("手机", phones.getCategoryLabel());
        assertEquals(9L, phones.getTotalCount());
        assertEquals(7L, phones.getPricedCount());
        assertEquals(2L, phones.getUnpricedCount());
        assertEquals(5, phones.getBuckets().size());
        assertEquals(1L, phones.getBuckets().get(0).getCount()); // 2000以下: 1999.99
        assertEquals(2L, phones.getBuckets().get(1).getCount()); // 2000-3999: 2000, 3999
        assertEquals(1L, phones.getBuckets().get(2).getCount()); // 4000-5999: 4000
        assertEquals(1L, phones.getBuckets().get(3).getCount()); // 6000-7999: 6000
        assertEquals(2L, phones.getBuckets().get(4).getCount()); // 8000及以上: 8000, 19999

        // 全无报价品类（如 mobile-socs）
        when(deviceMapper.selectPriceValuesByCategory("mobile-socs")).thenReturn(List.of());
        when(deviceMapper.countUnpricedByCategory("mobile-socs")).thenReturn(154L);
        PriceDistributionVO socs = dashboardService.getPriceDistribution("mobile-socs");
        assertEquals(154L, socs.getTotalCount());
        assertEquals(0L, socs.getPricedCount());
        assertEquals(154L, socs.getUnpricedCount());
        assertEquals(0L, socs.getBuckets().stream().mapToLong(b -> b.getCount()).sum());

        assertThrows(BusinessException.class, () -> dashboardService.getPriceDistribution("invalid"));
    }

}
