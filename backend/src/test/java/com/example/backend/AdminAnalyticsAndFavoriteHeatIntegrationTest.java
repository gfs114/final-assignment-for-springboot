package com.example.backend;

import com.example.backend.util.RedisUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 验证收藏联动热度（含防刷分与防负分）、后台真实热度 Top 10（不混入补齐项）及按品类价格分布统计。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAnalyticsAndFavoriteHeatIntegrationTest extends SessionIntegrationSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RedisUtils redisUtils;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<Long> createdDeviceIds = new ArrayList<>();
    private String adminToken;
    private String userToken;
    private Long userId;

    @BeforeEach
    void setUp() throws Exception {
        adminToken = login("admin", "admin123");
        userToken = login("user01", "user123456");
        userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE username = 'user01'", Long.class);
    }

    @AfterEach
    void tearDown() {
        for (Long id : createdDeviceIds) {
            String member = String.valueOf(id);
            redisUtils.zRemove("device:hot:all", member);
            redisUtils.zRemove("device:hot:phones", member);
            redisUtils.zRemove("device:hot:tablets", member);
            redisUtils.zRemove("device:hot:cpus", member);
            jdbcTemplate.update("DELETE FROM user_favorite_versions WHERE device_id = ?", id);
            jdbcTemplate.update("DELETE FROM user_favorites WHERE device_id = ?", id);
            jdbcTemplate.update("DELETE FROM devices WHERE id = ?", id);
        }
        createdDeviceIds.clear();
    }

    private long insertTestDevice(String category, Integer priceValue, int deleted) {
        String slug = "it-analytics-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO devices(slug, category, brand, root_brand, name, released, price, price_value, summary, specs, deleted) "
                        + "VALUES (?, ?, 'Apple', 'Apple', ?, '2026-11', ?, ?, '分析测试设备', JSON_OBJECT(), ?)",
                slug,
                category,
                slug,
                priceValue != null ? ("¥" + priceValue) : "暂无报价",
                priceValue,
                deleted
        );
        Long id = jdbcTemplate.queryForObject("SELECT id FROM devices WHERE slug = ?", Long.class, slug);
        assertNotNull(id);
        createdDeviceIds.add(id);
        return id;
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return trackToken(objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("token").asText());
    }

    @Test
    void favoriteHeatSyncPreventsSpamAndNegativeScores() throws Exception {
        long deviceId = insertTestDevice("phones", 4999, 0);
        String member = String.valueOf(deviceId);

        assertNull(redisUtils.zScore("device:hot:all", member));
        assertNull(redisUtils.zScore("device:hot:phones", member));

        // 1. 新增收藏成功后全站与品类热度各 +3。
        mockMvc.perform(post("/api/user/favorites/" + deviceId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true));
        assertEquals(3.0, redisUtils.zScore("device:hot:all", member));
        assertEquals(3.0, redisUtils.zScore("device:hot:phones", member));

        // 2. 重复收藏同一设备不重复加分（+0）。
        mockMvc.perform(post("/api/user/favorites/" + deviceId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());
        assertEquals(3.0, redisUtils.zScore("device:hot:all", member));
        assertEquals(3.0, redisUtils.zScore("device:hot:phones", member));

        // 3. 浏览详情 +1（变为 4），取消收藏 -3（回落到 1，不归零）。
        String slug = jdbcTemplate.queryForObject("SELECT slug FROM devices WHERE id = ?", String.class, deviceId);
        mockMvc.perform(get("/api/devices/" + slug))
                .andExpect(status().isOk());
        assertEquals(4.0, redisUtils.zScore("device:hot:all", member));
        assertEquals(4.0, redisUtils.zScore("device:hot:phones", member));

        mockMvc.perform(delete("/api/user/favorites/" + deviceId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(false));
        assertEquals(1.0, redisUtils.zScore("device:hot:all", member));
        assertEquals(1.0, redisUtils.zScore("device:hot:phones", member));

        // 4. 重复取消收藏不扣分。
        mockMvc.perform(delete("/api/user/favorites/" + deviceId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());
        assertEquals(1.0, redisUtils.zScore("device:hot:all", member));

        // 5. 历史收藏（Redis 中无分值）取消收藏后不写入负分。
        long historyDeviceId = insertTestDevice("phones", 3999, 0);
        String historyMember = String.valueOf(historyDeviceId);
        jdbcTemplate.update("INSERT INTO user_favorites(user_id, device_id) VALUES (?, ?)", userId, historyDeviceId);
        mockMvc.perform(delete("/api/user/favorites/" + historyDeviceId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());
        assertNull(redisUtils.zScore("device:hot:all", historyMember));
        assertNull(redisUtils.zScore("device:hot:phones", historyMember));

        // 6. 仅含收藏分（3）的设备取消收藏后应移出榜单，避免 0 分残留。
        long exactZeroDeviceId = insertTestDevice("phones", 2999, 0);
        String exactZeroMember = String.valueOf(exactZeroDeviceId);
        mockMvc.perform(post("/api/user/favorites/" + exactZeroDeviceId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());
        assertEquals(3.0, redisUtils.zScore("device:hot:all", exactZeroMember));
        mockMvc.perform(delete("/api/user/favorites/" + exactZeroDeviceId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());
        assertNull(redisUtils.zScore("device:hot:all", exactZeroMember));
        assertNull(redisUtils.zScore("device:hot:phones", exactZeroMember));

        redisUtils.delete("device:slug:" + slug);
        redisUtils.delete("device:id:" + deviceId);
    }

    @Test
    void adminRealHotRankingExcludesFallbackAndDeletedDevices() throws Exception {
        long topDeviceId = insertTestDevice("tablets", 3299, 0);
        long deletedDeviceId = insertTestDevice("tablets", 2999, 1);

        // 给测试设备写入极高热度确保进入 Top 10，同时给已删除设备写入更高热度以验证过滤。
        redisUtils.zIncrBy("device:hot:all", String.valueOf(topDeviceId), 99999.0);
        redisUtils.zIncrBy("device:hot:tablets", String.valueOf(topDeviceId), 99999.0);
        redisUtils.zIncrBy("device:hot:all", String.valueOf(deletedDeviceId), 199999.0);
        redisUtils.zIncrBy("device:hot:tablets", String.valueOf(deletedDeviceId), 199999.0);

        MvcResult res = mockMvc.perform(get("/api/admin/dashboard/hot")
                        .param("category", "tablets")
                        .param("limit", "10")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value("tablets"))
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.items[0].id").value(topDeviceId))
                .andExpect(jsonPath("$.data.items[0].heatScore").value(99999))
                .andReturn();

        JsonNode items = objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("items");
        for (JsonNode item : items) {
            assertNotEquals(deletedDeviceId, item.path("id").asLong());
            assertTrue(item.path("heatScore").asLong() > 0, "后台真实热度榜不应混入 0 分或按发布日期补齐的设备");
        }

        // 无真实热度记录时应返回空数组而非按发布日期补齐。
        redisUtils.zRemove("device:hot:tablets", String.valueOf(topDeviceId), String.valueOf(deletedDeviceId));
        if (redisUtils.zReverseRange("device:hot:tablets", 0, 0).isEmpty()) {
            mockMvc.perform(get("/api/admin/dashboard/hot")
                            .param("category", "tablets")
                            .param("limit", "10")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.available").value(true))
                    .andExpect(jsonPath("$.data.items.length()").value(0));
        }

        // 校验非法参数与普通用户无权限。
        mockMvc.perform(get("/api/admin/dashboard/hot")
                        .param("category", "invalid-cat")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/api/admin/dashboard/hot")
                        .param("limit", "0")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/api/admin/dashboard/hot")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminPriceDistributionBucketsByCategoryAndExcludesDeleted() throws Exception {
        // 插入一台已逻辑删除的 CPU（无报价），验证不计入统计。
        insertTestDevice("cpus", null, 1);
        insertTestDevice("cpus", 2999, 1);

        // 1. 手机品类：全部有报价，区间合计等于 pricedCount。
        MvcResult phoneRes = mockMvc.perform(get("/api/admin/dashboard/price-distribution")
                        .param("category", "phones")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value("phones"))
                .andExpect(jsonPath("$.data.categoryLabel").value("手机"))
                .andExpect(jsonPath("$.data.pricedCount").value(939))
                .andExpect(jsonPath("$.data.unpricedCount").value(0))
                .andExpect(jsonPath("$.data.totalCount").value(939))
                .andExpect(jsonPath("$.data.buckets.length()").value(5))
                .andReturn();
        assertBucketSumMatchesPriced(phoneRes);

        // 2. CPU 品类：存在大量暂无报价设备，单独统计且不受已删除测试记录干扰。
        MvcResult cpuRes = mockMvc.perform(get("/api/admin/dashboard/price-distribution")
                        .param("category", "cpus")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pricedCount").value(129))
                .andExpect(jsonPath("$.data.unpricedCount").value(198))
                .andExpect(jsonPath("$.data.totalCount").value(327))
                .andReturn();
        assertBucketSumMatchesPriced(cpuRes);

        // 3. 手机处理器：全部暂无报价。
        MvcResult socRes = mockMvc.perform(get("/api/admin/dashboard/price-distribution")
                        .param("category", "mobile-socs")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pricedCount").value(0))
                .andExpect(jsonPath("$.data.unpricedCount").value(154))
                .andExpect(jsonPath("$.data.totalCount").value(154))
                .andReturn();
        assertBucketSumMatchesPriced(socRes);

        // 4. Dashboard 聚合接口同时返回 hotRanking 与默认手机 priceDistribution。
        mockMvc.perform(get("/api/admin/dashboard")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hotRanking.category").value("all"))
                .andExpect(jsonPath("$.data.hotRanking.available").value(true))
                .andExpect(jsonPath("$.data.priceDistribution.category").value("phones"))
                .andExpect(jsonPath("$.data.priceDistribution.totalCount").value(939));

        // 5. 非法品类与越权校验。
        mockMvc.perform(get("/api/admin/dashboard/price-distribution")
                        .param("category", "bad")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/api/admin/dashboard/price-distribution")
                        .param("category", "phones")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    private void assertBucketSumMatchesPriced(MvcResult res) throws Exception {
        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
        long sum = 0L;
        for (JsonNode bucket : data.path("buckets")) {
            sum += bucket.path("count").asLong();
        }
        assertEquals(data.path("pricedCount").asLong(), sum);
    }

}
