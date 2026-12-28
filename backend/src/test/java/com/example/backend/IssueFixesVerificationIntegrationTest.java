package com.example.backend;

import com.example.backend.config.JwtUtils;
import com.example.backend.service.DeviceService;
import com.example.backend.util.RedisUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 针对问题排查报告全部后端修复项的端到端集成验证。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IssueFixesVerificationIntegrationTest extends SessionIntegrationSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private DeviceService deviceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtUtils jwtUtils;

    @Autowired
    private RedisUtils redisUtils;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void issue01PriceSyncIssue11SlugSearchAndIssue12BriefSpecs() throws Exception {
        // Issue 01: Pixel 8a 起步价已对齐至 3599，按 4000 预算筛选可命中
        mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"keyword\":\"Pixel 8a\",\"maxPrice\":4000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].slug").value("google-pixel-8a"))
                .andExpect(jsonPath("$.data.records[0].priceValue").value(3599))
                .andExpect(jsonPath("$.data.records[0].specs").isMap());

        // Issue 11 & 12: 按完整 slug 搜索可命中且分页项带出关键规格 specs
        MvcResult slugRes = mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"keyword\":\"apple-iphone-16-pro\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode slugRecords = objectMapper.readTree(slugRes.getResponse().getContentAsString())
                .path("data").path("records");
        JsonNode proRecord = null;
        for (JsonNode item : slugRecords) {
            if ("apple-iphone-16-pro".equals(item.path("slug").asString())) {
                proRecord = item;
                break;
            }
        }
        assertNotNull(proRecord);
        JsonNode specsNode = proRecord.path("specs");
        assertTrue(specsNode.isObject() && specsNode.size() >= 1 && specsNode.size() <= 4);
    }

    @Test
    void issue02NullableFieldClearAndIssue01SaveSkuSyncAndIssue09AdminReadNoSideEffect() throws Exception {
        String adminToken = loginAndGetToken("admin", "admin123", false);
        String suffix = String.valueOf(System.currentTimeMillis());
        String slug = "it-null-check-" + suffix;
        Long deviceId = null;
        Long articleId = null;
        try {
            // 创建带 SKU 报价的设备，提交更高主表价时后端仍以最低 SKU 价校准
            MvcResult devCreate = mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"" + slug + "\",\"category\":\"phones\",\"brand\":\"Apple\",\"name\":\"IT Null Test " + suffix + "\",\"price\":\"¥9999 起\",\"priceValue\":9999,\"skus\":[{\"ram\":\"8GB\",\"rom\":\"128GB\",\"priceValue\":3599},{\"ram\":\"8GB\",\"rom\":\"256GB\",\"priceValue\":3999}]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.priceValue").value(3599))
                    .andExpect(jsonPath("$.data.price").value("¥3599 起"))
                    .andReturn();
            deviceId = objectMapper.readTree(devCreate.getResponse().getContentAsString())
                    .path("data").path("id").asLong();

            // Issue 09: 后台获取设备详情不增加 Redis 热度
            Double heatBefore = redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(deviceId));
            mockMvc.perform(get("/api/admin/devices/" + deviceId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(deviceId));
            Double heatAfter = redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(deviceId));
            assertEquals(heatBefore, heatAfter);

            // Issue 02: 清空设备 SKU 与 priceValue 后库中 price_value 确为 NULL
            mockMvc.perform(put("/api/admin/devices/" + deviceId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"editVersion\":0,\"slug\":\"" + slug + "\",\"category\":\"phones\",\"brand\":\"Apple\",\"name\":\"IT Null Test " + suffix + "\",\"price\":null,\"priceValue\":null,\"skus\":[]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.priceValue").doesNotExist());
            Object dbPriceVal = jdbcTemplate.queryForObject("SELECT price_value FROM devices WHERE id = ?", Object.class, deviceId);
            assertNull(dbPriceVal);

            // Issue 02 & 09: 文章清空摘要/封面/关联设备生效，且后台读取详情不增浏览量
            MvcResult artCreate = mockMvc.perform(post("/api/admin/articles")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"IT Article " + suffix + "\",\"category\":\"review\",\"summary\":\"初始摘要\",\"coverImage\":\"/images/phones/apple-iphone-16.jpg\",\"content\":\"正文\",\"relatedDeviceId\":" + deviceId + ",\"status\":1}"))
                    .andExpect(status().isOk())
                    .andReturn();
            articleId = objectMapper.readTree(artCreate.getResponse().getContentAsString())
                    .path("data").path("id").asLong();

            mockMvc.perform(get("/api/admin/articles/" + articleId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.viewCount").value(0));
            Integer viewsInDb = jdbcTemplate.queryForObject("SELECT view_count FROM articles WHERE id = ?", Integer.class, articleId);
            assertEquals(0, viewsInDb);

            mockMvc.perform(put("/api/admin/articles/" + articleId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"IT Article " + suffix + "\",\"category\":\"review\",\"summary\":null,\"coverImage\":null,\"content\":\"正文\",\"relatedDeviceId\":null,\"status\":1}"))
                    .andExpect(status().isOk());
            var artRow = jdbcTemplate.queryForMap("SELECT summary, cover_image, related_device_id FROM articles WHERE id = ?", articleId);
            assertNull(artRow.get("summary"));
            assertNull(artRow.get("cover_image"));
            assertNull(artRow.get("related_device_id"));
        } finally {
            if (articleId != null) {
                jdbcTemplate.update("DELETE FROM articles WHERE id = ?", articleId);
            }
            if (deviceId != null) {
                jdbcTemplate.update("DELETE FROM device_skus WHERE device_id = ?", deviceId);
                jdbcTemplate.update("DELETE FROM user_favorites WHERE device_id = ?", deviceId);
                jdbcTemplate.update("DELETE FROM devices WHERE id = ?", deviceId);
                redisUtils.zRemove("device:hot:all", String.valueOf(deviceId));
                redisUtils.zRemove("device:hot:phones", String.valueOf(deviceId));
            }
            redisUtils.deleteByPattern("device:*");
        }
    }

    @Test
    void issue03BrandRenameCascadeCycleGuardDeleteProtectionAndNullableClear() throws Exception {
        String adminToken = loginAndGetToken("admin", "admin123", false);
        String suffix = String.valueOf(System.currentTimeMillis());
        String parentOld = "ITParentOld" + suffix;
        String parentNew = "ITParentNew" + suffix;
        String childName = "ITChild" + suffix;
        String devSlug = "it-brand-dev-" + suffix;
        Long parentId = null;
        Long childId = null;
        Long deviceId = null;
        try {
            MvcResult pRes = mockMvc.perform(post("/api/admin/brands")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + parentOld + "\",\"logo\":\"/images/brands/apple.png\",\"effectiveFrom\":\"2020-01\",\"effectiveTo\":\"2026-12\"}"))
                    .andExpect(status().isOk())
                    .andReturn();
            parentId = objectMapper.readTree(pRes.getResponse().getContentAsString()).path("data").path("id").asLong();

            MvcResult cRes = mockMvc.perform(post("/api/admin/brands")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + childName + "\",\"parentName\":\"" + parentOld + "\",\"relationType\":\"subbrand\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.level").value(2))
                    .andExpect(jsonPath("$.data.rootName").value(parentOld))
                    .andReturn();
            childId = objectMapper.readTree(cRes.getResponse().getContentAsString()).path("data").path("id").asLong();

            // 禁止自引用、不存在的父品牌和环路
            mockMvc.perform(put("/api/admin/brands/" + parentId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + parentOld + "\",\"parentName\":\"" + parentOld + "\"}"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(put("/api/admin/brands/" + parentId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + parentOld + "\",\"parentName\":\"NoSuchParent_" + suffix + "\"}"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(put("/api/admin/brands/" + parentId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + parentOld + "\",\"parentName\":\"" + childName + "\"}"))
                    .andExpect(status().isBadRequest());

            // 创建挂载子品牌的设备
            MvcResult dRes = mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"" + devSlug + "\",\"category\":\"phones\",\"brand\":\"" + childName + "\",\"name\":\"IT Brand Phone " + suffix + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.parentBrand").value(parentOld))
                    .andExpect(jsonPath("$.data.rootBrand").value(parentOld))
                    .andReturn();
            deviceId = objectMapper.readTree(dRes.getResponse().getContentAsString()).path("data").path("id").asLong();

            // 存在子品牌或关联设备时拒绝删除
            mockMvc.perform(delete("/api/admin/brands/" + parentId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(delete("/api/admin/brands/" + childId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isBadRequest());

            // 父品牌改名并清空 logo/effectiveFrom/effectiveTo，联动子品牌与设备
            mockMvc.perform(put("/api/admin/brands/" + parentId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + parentNew + "\",\"parentName\":null,\"logo\":null,\"effectiveFrom\":null,\"effectiveTo\":null}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value(parentNew));

            var parentRow = jdbcTemplate.queryForMap("SELECT logo, effective_from, effective_to FROM brands WHERE id = ?", parentId);
            assertNull(parentRow.get("logo"));
            assertNull(parentRow.get("effective_from"));
            assertNull(parentRow.get("effective_to"));

            var childRow = jdbcTemplate.queryForMap("SELECT parent_name, root_name FROM brands WHERE id = ?", childId);
            assertEquals(parentNew, childRow.get("parent_name"));
            assertEquals(parentNew, childRow.get("root_name"));

            var devRow = jdbcTemplate.queryForMap("SELECT parent_brand, root_brand FROM devices WHERE id = ?", deviceId);
            assertEquals(parentNew, devRow.get("parent_brand"));
            assertEquals(parentNew, devRow.get("root_brand"));

            // 子品牌清空 parentName 变为独立品牌
            mockMvc.perform(put("/api/admin/brands/" + childId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + childName + "\",\"parentName\":null,\"relationType\":\"independent\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.level").value(1))
                    .andExpect(jsonPath("$.data.rootName").value(childName));
            var childAfter = jdbcTemplate.queryForMap("SELECT parent_name, root_name, level FROM brands WHERE id = ?", childId);
            assertNull(childAfter.get("parent_name"));
            assertEquals(childName, childAfter.get("root_name"));
            assertEquals(1, ((Number) childAfter.get("level")).intValue());
        } finally {
            if (deviceId != null) {
                jdbcTemplate.update("DELETE FROM devices WHERE id = ?", deviceId);
            }
            if (childId != null) {
                jdbcTemplate.update("DELETE FROM brands WHERE id = ?", childId);
            }
            if (parentId != null) {
                jdbcTemplate.update("DELETE FROM brands WHERE id = ?", parentId);
            }
            redisUtils.deleteByPattern("brand:*");
            redisUtils.deleteByPattern("device:*");
        }
    }

    @Test
    @Transactional
    void issue04RememberMeSevenDayJwtAndIssue06FavoritesHydration() throws Exception {
        jdbcTemplate.update("DELETE FROM user_favorites WHERE user_id = (SELECT id FROM users WHERE username = 'user01')");
        // Issue 04: 区分 24 小时会话登录与 7 天免登录 JWT 过期时间
        MvcResult normalRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"user01\",\"password\":\"user123456\",\"rememberMe\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expiresIn").value(86400000L))
                .andReturn();
        String normalToken = objectMapper.readTree(normalRes.getResponse().getContentAsString())
                .path("data").path("token").asString();

        MvcResult rememberRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"user01\",\"password\":\"user123456\",\"rememberMe\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expiresIn").value(604800000L))
                .andReturn();
        String rememberToken = objectMapper.readTree(rememberRes.getResponse().getContentAsString())
                .path("data").path("token").asString();

        Date normalExp = jwtUtils.extractExpiration(normalToken);
        Date rememberExp = jwtUtils.extractExpiration(rememberToken);
        long diffHours = (rememberExp.getTime() - normalExp.getTime()) / (1000L * 3600L);
        assertTrue(diffHours >= 143 && diffHours <= 145);

        // Issue 06: 收藏后分页接口与 /ids 接口均返回准确收藏状态
        Long deviceId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE slug = 'apple-iphone-16-pro' AND deleted = 0", Long.class);
        mockMvc.perform(post("/api/user/favorites/" + deviceId)
                        .header("Authorization", "Bearer " + normalToken))
                .andExpect(status().isOk());

        MvcResult favPageRes = mockMvc.perform(post("/api/devices/page")
                        .header("Authorization", "Bearer " + normalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"keyword\":\"apple-iphone-16-pro\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode favRecords = objectMapper.readTree(favPageRes.getResponse().getContentAsString())
                .path("data").path("records");
        Boolean proFav = null;
        Boolean maxFav = null;
        for (JsonNode item : favRecords) {
            if ("apple-iphone-16-pro".equals(item.path("slug").asString())) {
                proFav = item.path("favorited").asBoolean();
            } else if ("apple-iphone-16-pro-max".equals(item.path("slug").asString())) {
                maxFav = item.path("favorited").asBoolean();
            }
        }
        assertEquals(Boolean.TRUE, proFav);
        assertEquals(Boolean.FALSE, maxFav);

        MvcResult idsRes = mockMvc.perform(get("/api/user/favorites/ids")
                        .header("Authorization", "Bearer " + normalToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode idsArr = objectMapper.readTree(idsRes.getResponse().getContentAsString()).path("data");
        List<Long> favIds = new ArrayList<>();
        for (JsonNode n : idsArr) {
            favIds.add(n.asLong());
        }
        assertTrue(favIds.contains(deviceId));
    }

    @Test
    void issue08ExactChipMatchingAndIssue10CrossDeviceCacheEviction() throws Exception {
        redisUtils.deleteByPattern("device:slug:*");
        redisUtils.deleteByPattern("device:id:*");

        // Issue 08: iPhone 16 Pro 只关联 Apple A18 Pro，不误关联 Apple A18
        MvcResult iphoneRes = mockMvc.perform(get("/api/devices/apple-iphone-16-pro"))
                .andExpect(status().isOk())
                .andReturn();
        List<String> iphoneChips = extractNames(iphoneRes, "relatedChips");
        assertTrue(iphoneChips.contains("Apple A18 Pro"));
        assertFalse(iphoneChips.contains("Apple A18"));

        // Issue 08: Pixel 8 只关联 Google Tensor G3，不误关联 Google Tensor
        MvcResult pixelRes = mockMvc.perform(get("/api/devices/google-pixel-8"))
                .andExpect(status().isOk())
                .andReturn();
        List<String> pixelChips = extractNames(pixelRes, "relatedChips");
        assertTrue(pixelChips.contains("Google Tensor G3"));
        assertFalse(pixelChips.contains("Google Tensor"));

        // Issue 08 反向: Apple A18 关联整机不包含 iPhone 16 Pro
        MvcResult a18Res = mockMvc.perform(get("/api/devices/apple-a18"))
                .andExpect(status().isOk())
                .andReturn();
        List<String> a18Devices = extractNames(a18Res, "relatedDevices");
        assertFalse(a18Devices.contains("Apple iPhone 16 Pro"));

        // Issue 10: 预热某设备详情缓存后，删除另一设备会清理全部详情缓存，避免同类推荐残留已删设备
        String adminToken = loginAndGetToken("admin", "admin123", false);
        String suffix = String.valueOf(System.currentTimeMillis());
        String tempSlug = "it-cache-evict-" + suffix;
        Long tempId = null;
        try {
            MvcResult createRes = mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"" + tempSlug + "\",\"category\":\"phones\",\"brand\":\"Apple\",\"name\":\"IT Cache Phone " + suffix + "\",\"released\":\"2026-12\"}"))
                    .andExpect(status().isOk())
                    .andReturn();
            tempId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data").path("id").asLong();

            // 重新查询 iPhone 16 Pro 写入详情缓存
            mockMvc.perform(get("/api/devices/apple-iphone-16-pro")).andExpect(status().isOk());
            assertNotNull(redisUtils.get("device:slug:apple-iphone-16-pro"));

            // 删除 tempId 后，其他设备（apple-iphone-16-pro）详情缓存也应一并失效
            mockMvc.perform(delete("/api/admin/devices/" + tempId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk());
            assertNull(redisUtils.get("device:slug:apple-iphone-16-pro"));
        } finally {
            if (tempId != null) {
                jdbcTemplate.update("DELETE FROM devices WHERE id = ?", tempId);
            }
            redisUtils.deleteByPattern("device:*");
        }
    }

    @Test
    void round2Issue02DeleteDeviceClearsArticleLinkAndIssue10And11Timestamps() throws Exception {
        String adminToken = loginAndGetToken("admin", "admin123", false);
        String suffix = String.valueOf(System.currentTimeMillis());
        String devSlug = "it-r2-link-" + suffix;
        Long devId = null;
        Long artId = null;
        try {
            MvcResult devRes = mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"" + devSlug + "\",\"category\":\"phones\",\"brand\":\"Apple\",\"name\":\"IT R2 Link " + suffix + "\"}"))
                    .andExpect(status().isOk())
                    .andReturn();
            devId = objectMapper.readTree(devRes.getResponse().getContentAsString()).path("data").path("id").asLong();

            MvcResult artRes = mockMvc.perform(post("/api/admin/articles")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"IT R2 Art " + suffix + "\",\"category\":\"review\",\"content\":\"正文\",\"relatedDeviceId\":" + devId + ",\"status\":1}"))
                    .andExpect(status().isOk())
                    .andReturn();
            artId = objectMapper.readTree(artRes.getResponse().getContentAsString()).path("data").path("id").asLong();

            // 将两个表 updated_at 回拨至 2025-01-01，用于验证更新刷新与阅读不改时间
            jdbcTemplate.update("UPDATE devices SET updated_at = '2025-01-01 00:00:00' WHERE id = ?", devId);
            jdbcTemplate.update("UPDATE articles SET updated_at = '2025-01-01 00:00:00' WHERE id = ?", artId);

            mockMvc.perform(get("/api/devices/" + devSlug)).andExpect(status().isOk());
            assertNotNull(redisUtils.get("device:slug:" + devSlug));
            assertNotNull(redisUtils.get("device:id:" + devId));
            // Issue #11: 前台阅读文章增加浏览量但 updated_at 保持原值
            mockMvc.perform(get("/api/articles/" + artId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.viewCount").value(1));
            assertNull(redisUtils.get("device:slug:" + devSlug));
            assertNull(redisUtils.get("device:id:" + devId));
            mockMvc.perform(get("/api/devices/" + devSlug))
                    .andExpect(jsonPath("$.data.relatedArticles[0].viewCount").value(1));
            String artUpdatedAfterRead = jdbcTemplate.queryForObject(
                    "SELECT DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s') FROM articles WHERE id = ?", String.class, artId);
            assertEquals("2025-01-01 00:00:00", artUpdatedAfterRead);

            // Issue #10: 后台编辑设备后 updated_at 必须被覆写为新时间
            mockMvc.perform(put("/api/admin/devices/" + devId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"editVersion\":0,\"slug\":\"" + devSlug + "\",\"category\":\"phones\",\"brand\":\"Apple\",\"name\":\"IT R2 Link Updated " + suffix + "\"}"))
                    .andExpect(status().isOk());
            String devUpdatedAfterEdit = jdbcTemplate.queryForObject(
                    "SELECT DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s') FROM devices WHERE id = ?", String.class, devId);
            assertFalse("2025-01-01 00:00:00".equals(devUpdatedAfterEdit));

            // Issue #2: 删除设备后文章 related_device_id 自动置空，继续编辑文章标题可直接保存成功
            mockMvc.perform(delete("/api/admin/devices/" + devId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk());
            Object relatedAfterDelete = jdbcTemplate.queryForObject(
                    "SELECT related_device_id FROM articles WHERE id = ?", Object.class, artId);
            assertNull(relatedAfterDelete);

            mockMvc.perform(put("/api/admin/articles/" + artId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"IT R2 Art Renamed " + suffix + "\",\"category\":\"review\",\"content\":\"正文\",\"relatedDeviceId\":null,\"status\":1}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.title").value("IT R2 Art Renamed " + suffix));
        } finally {
            if (artId != null) {
                jdbcTemplate.update("DELETE FROM articles WHERE id = ?", artId);
            }
            if (devId != null) {
                jdbcTemplate.update("DELETE FROM devices WHERE id = ?", devId);
            }
            redisUtils.deleteByPattern("device:slug:*");
            redisUtils.deleteByPattern("device:id:*");
        }
    }

    @Test
    void round2Issue03ThreeLevelBrandCascadeAndIssue07HistoricalWindowAndIssue09DirectCount() throws Exception {
        String adminToken = loginAndGetToken("admin", "admin123", false);
        String suffix = String.valueOf(System.currentTimeMillis());
        String grpName = "ITGrp" + suffix;
        String l1Name = "ITL1" + suffix;
        String l2Name = "ITL2" + suffix;
        String l3Name = "ITL3" + suffix;
        Long grpId = null;
        Long l1Id = null;
        Long l2Id = null;
        Long l3Id = null;
        Long devL2Id = null;
        Long devL3Id = null;
        Long realmeOldId = null;
        Long realmeNewId = null;
        try {
            grpId = createBrandAndGetId(adminToken, "{\"name\":\"" + grpName + "\"}");
            l1Id = createBrandAndGetId(adminToken, "{\"name\":\"" + l1Name + "\"}");
            l2Id = createBrandAndGetId(adminToken, "{\"name\":\"" + l2Name + "\",\"parentName\":\"" + l1Name + "\",\"relationType\":\"subsidiary\"}");
            l3Id = createBrandAndGetId(adminToken, "{\"name\":\"" + l3Name + "\",\"parentName\":\"" + l2Name + "\",\"relationType\":\"subbrand\"}");

            devL2Id = createDeviceAndGetId(adminToken, "{\"slug\":\"it-l2-dev-" + suffix + "\",\"category\":\"phones\",\"brand\":\"" + l2Name + "\",\"name\":\"IT L2 Phone " + suffix + "\"}");
            devL3Id = createDeviceAndGetId(adminToken, "{\"slug\":\"it-l3-dev-" + suffix + "\",\"category\":\"phones\",\"brand\":\"" + l3Name + "\",\"name\":\"IT L3 Phone " + suffix + "\"}");

            // 移动整棵树会产生四级后代，应回滚；只移动二级分支则合法。
            mockMvc.perform(put("/api/admin/brands/" + l1Id)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + l1Name + "\",\"parentName\":\"" + grpName + "\",\"relationType\":\"subsidiary\"}"))
                    .andExpect(status().isBadRequest());
            assertEquals(1, jdbcTemplate.queryForObject("SELECT level FROM brands WHERE id = ?", Integer.class, l1Id));
            assertEquals(l1Name, jdbcTemplate.queryForObject("SELECT root_brand FROM devices WHERE id = ?", String.class, devL3Id));
            mockMvc.perform(put("/api/admin/brands/" + l2Id)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"" + l2Name + "\",\"parentName\":\"" + grpName + "\",\"relationType\":\"subsidiary\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.rootName").value(grpName))
                    .andExpect(jsonPath("$.data.level").value(2));

            assertEquals(grpName, jdbcTemplate.queryForObject("SELECT root_name FROM brands WHERE id = ?", String.class, l3Id));
            assertEquals(3, jdbcTemplate.queryForObject("SELECT level FROM brands WHERE id = ?", Integer.class, l3Id));
            assertEquals(grpName, jdbcTemplate.queryForObject("SELECT root_brand FROM devices WHERE id = ?", String.class, devL2Id));
            assertEquals(grpName, jdbcTemplate.queryForObject("SELECT root_brand FROM devices WHERE id = ?", String.class, devL3Id));

            // Issue #7: 真我 2025-08 独立期设备不归属 OPPO，2026-06 回归后设备归属 OPPO
            MvcResult rOld = mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"it-realme-2025-" + suffix + "\",\"category\":\"phones\",\"brand\":\"真我\",\"released\":\"2025-08\",\"name\":\"IT Realme Old " + suffix + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.parentBrand").doesNotExist())
                    .andExpect(jsonPath("$.data.rootBrand").value("真我"))
                    .andReturn();
            realmeOldId = objectMapper.readTree(rOld.getResponse().getContentAsString()).path("data").path("id").asLong();

            MvcResult rNew = mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"it-realme-2026-" + suffix + "\",\"category\":\"phones\",\"brand\":\"真我\",\"released\":\"2026-06\",\"name\":\"IT Realme New " + suffix + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.parentBrand").value("OPPO"))
                    .andExpect(jsonPath("$.data.rootBrand").value("OPPO"))
                    .andReturn();
            realmeNewId = objectMapper.readTree(rNew.getResponse().getContentAsString()).path("data").path("id").asLong();

            // Issue #9: 品牌树同时返回含子品牌 deviceCount 与直属 directDeviceCount
            redisUtils.deleteByPattern("brand:tree:*");
            MvcResult treeRes = mockMvc.perform(get("/api/brands/tree"))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode roots = objectMapper.readTree(treeRes.getResponse().getContentAsString()).path("data");
            JsonNode xiaomiNode = null;
            for (JsonNode n : roots) {
                if ("小米".equals(n.path("name").asString())) {
                    xiaomiNode = n;
                    break;
                }
            }
            assertNotNull(xiaomiNode);
            assertEquals(201L, xiaomiNode.path("deviceCount").asLong());
            assertEquals(94L, xiaomiNode.path("directDeviceCount").asLong());
        } finally {
            for (Long did : new Long[]{devL2Id, devL3Id, realmeOldId, realmeNewId}) {
                if (did != null) {
                    jdbcTemplate.update("DELETE FROM devices WHERE id = ?", did);
                }
            }
            for (Long bid : new Long[]{l3Id, l2Id, l1Id, grpId}) {
                if (bid != null) {
                    jdbcTemplate.update("DELETE FROM brands WHERE id = ?", bid);
                }
            }
            redisUtils.deleteByPattern("brand:tree:*");
            redisUtils.deleteByPattern("device:slug:*");
            redisUtils.deleteByPattern("device:id:*");
        }
    }

    @Test
    void round2Issue12FailedCompareNoHeatAndIssue13FlushPreservesHotRanking() throws Exception {
        String adminToken = loginAndGetToken("admin", "admin123", false);
        Long phoneId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE slug = 'apple-iphone-16-pro' AND deleted = 0", Long.class);
        Long laptopId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE category = 'laptops' AND deleted = 0 LIMIT 1", Long.class);

        Double beforePhone = redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(phoneId));
        Double beforeLaptop = redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(laptopId));

        // Issue #12: 跨品类对比失败（400）不应改变任一设备的热度分值
        mockMvc.perform(get("/api/devices/compare").param("ids", phoneId + "," + laptopId))
                .andExpect(status().isBadRequest());
        assertEquals(beforePhone, redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(phoneId)));
        assertEquals(beforeLaptop, redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(laptopId)));

        // Issue #13: 清理业务缓存会删除详情缓存，但保留 device:hot:* 累计热度榜
        mockMvc.perform(get("/api/devices/apple-iphone-16-pro")).andExpect(status().isOk());
        assertNotNull(redisUtils.get("device:slug:apple-iphone-16-pro"));
        Double hotBeforeFlush = redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(phoneId));
        assertNotNull(hotBeforeFlush);

        mockMvc.perform(delete("/api/admin/cache/flush")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        assertNull(redisUtils.get("device:slug:apple-iphone-16-pro"));
        assertEquals(hotBeforeFlush, redisTemplate.opsForZSet().score("device:hot:all", String.valueOf(phoneId)));
    }

    @Test
    void matchesChipWithOmittedSpaces() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/devices/oppo-reno-9-pro-plus"))
                .andExpect(status().isOk()).andReturn();
        assertTrue(extractNames(result, "relatedChips").contains("高通 骁龙 8+ Gen 1"));
        MvcResult reverse = mockMvc.perform(get("/api/devices/mediatek-dimensity-8450"))
                .andExpect(status().isOk()).andReturn();
        assertTrue(extractNames(reverse, "relatedDevices").contains("OPPO K13 Turbo"));
    }

    @Test
    @Transactional
    void uncommittedReadingDoesNotInvalidateCache() throws Exception {
        String slug = "apple-iphone-16-pro";
        MvcResult before = mockMvc.perform(get("/api/devices/" + slug)).andExpect(status().isOk()).andReturn();
        JsonNode device = objectMapper.readTree(before.getResponse().getContentAsString()).path("data");
        JsonNode article = device.path("relatedArticles").get(0);
        long id = article.path("id").asLong();
        long views = article.path("viewCount").asLong();
        try {
            mockMvc.perform(get("/api/articles/" + id)).andExpect(status().isOk());
            assertNotNull(redisUtils.get("device:slug:" + slug));
            assertNotNull(redisUtils.get("device:id:" + device.path("id").asLong()));
            mockMvc.perform(get("/api/devices/" + slug))
                    .andExpect(jsonPath("$.data.relatedArticles[0].viewCount").value((int) views));
        } finally {
            redisUtils.delete("device:slug:" + slug);
            redisUtils.delete("device:id:" + device.path("id").asLong());
        }
    }

    @Test
    @Transactional
    void savesBasePriceAndPreservesOmittedSkuPrices() throws Exception {
        String token = loginAndGetToken("admin", "admin123", false);
        String fields = """
                "slug":"it-base-price","brand":"Apple","category":"phones","name":"IT Base Price"
                """.trim();
        Long id = createDeviceAndGetId(token, "{" + fields + ",\"priceValue\":99}");
        assertNull(redisUtils.get("device:slug:it-base-price"));
        long version = 0;
        for (String[] step : List.of(
                new String[]{"\"priceValue\":119,\"price\":\"¥99\"", "¥119"},
                new String[]{"\"priceValue\":null,\"price\":\"¥119\"", "暂无报价"},
                new String[]{"\"priceValue\":149,\"price\":\"暂无报价\"", "¥149"},
                new String[]{"\"skus\":[{\"label\":\"A\",\"priceValue\":299},{\"label\":\"B\",\"priceValue\":199}]", "¥199 起"},
                new String[]{"\"priceValue\":10", "¥199 起"},
                new String[]{"\"skus\":null", "¥199 起"},
                new String[]{"\"skus\":[]", "暂无报价"})) {
            mockMvc.perform(put("/api/admin/devices/" + id).header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"editVersion\":" + version++ + "," + fields + "," + step[0] + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.price").value(step[1]));
            if (step[1].endsWith("起")) {
                assertEquals(199, jdbcTemplate.queryForObject("SELECT price_value FROM devices WHERE id=?", Integer.class, id));
                assertEquals(2, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM device_skus WHERE device_id=?", Integer.class, id));
            }
        }
    }

    @Test
    @Transactional
    void missingRoleUsesSameFallbackForFilteringAndDisplay() throws Exception {
        String token = loginAndGetToken("admin", "admin123", false);
        jdbcTemplate.update("DELETE FROM user_roles WHERE user_id=(SELECT id FROM users WHERE username='user01')");
        mockMvc.perform(get("/api/admin/users").param("role", "USER").param("keyword", "user01")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].role").value("USER"));
        mockMvc.perform(get("/api/admin/users").param("role", "ADMIN")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].role").value("ADMIN"));
    }

    @Test
    void deletingDeviceSerializesFavoriteAndArticleWrites() throws Exception {
        String token = loginAndGetToken("admin", "admin123", false);
        String slug = "it-device-lock-" + System.nanoTime();
        Long id = createDeviceAndGetId(token, """
                {"slug":"%s","brand":"Apple","name":"%s","category":"phones"}
                """.formatted(slug, slug));
        var pool = Executors.newFixedThreadPool(2);
        try {
            mockMvc.perform(get("/api/devices/" + slug)).andExpect(status().isOk());
            TransactionStatus transaction = transactionManager.getTransaction(null);
            try {
                deviceService.deleteDevice(id);
                assertNotNull(redisUtils.get("device:slug:" + slug));
                // 两个独立请求应等待删除事务，提交后看到最新状态并拒绝关联。
                var favorite = pool.submit(() -> mockMvc.perform(post("/api/user/favorites/" + id)
                        .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus());
                var article = pool.submit(() -> mockMvc.perform(post("/api/admin/articles")
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"title":"%s","category":"review","content":"测试","relatedDeviceId":%d}
                                        """.formatted(slug, id)))
                        .andReturn().getResponse().getStatus());
                assertThrows(TimeoutException.class, () -> favorite.get(300, TimeUnit.MILLISECONDS));
                assertThrows(TimeoutException.class, () -> article.get(300, TimeUnit.MILLISECONDS));
                transactionManager.commit(transaction);
                assertNull(redisUtils.get("device:slug:" + slug));
                assertEquals(404, favorite.get(5, TimeUnit.SECONDS));
                assertEquals(404, article.get(5, TimeUnit.SECONDS));
            } finally {
                if (!transaction.isCompleted()) transactionManager.rollback(transaction);
            }
            assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM user_favorites WHERE device_id=?", Integer.class, id));
            assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM articles WHERE related_device_id=?", Integer.class, id));
        } finally {
            pool.shutdown();
            pool.awaitTermination(10, TimeUnit.SECONDS);
            jdbcTemplate.update("DELETE FROM articles WHERE title=?", slug);
            jdbcTemplate.update("DELETE FROM user_favorites WHERE device_id=?", id);
            jdbcTemplate.update("DELETE FROM devices WHERE id=?", id);
            redisUtils.delete("device:id:" + id);
            redisUtils.delete("device:slug:" + slug);
            redisUtils.zRemove("device:hot:all", id.toString());
            redisUtils.zRemove("device:hot:phones", id.toString());
        }
    }

    @Test
    void rejectsInvalidAdminFields() throws Exception {
        String bearer = "Bearer " + loginAndGetToken("admin", "admin123", false);
        for (String key : List.of("brand", "parentBrand", "rootBrand")) {
            String brand = key.equals("brand") ? "" : "\"brand\":\"Apple\",";
            mockMvc.perform(post("/api/admin/devices").header("Authorization", bearer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"slug":"bad-ref","name":"品牌校验","category":"phones",%s"%s":"不存在的品牌"}
                                    """.formatted(brand, key)))
                    .andExpect(status().isBadRequest());
        }
        for (String end : List.of("2025-01", "2026-13")) {
            mockMvc.perform(post("/api/admin/brands").header("Authorization", bearer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"窗口校验","effectiveFrom":"2026-01","effectiveTo":"%s"}
                                    """.formatted(end)))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/admin/articles").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"正文校验","category":"review","content":"%s"}
                                """.formatted("编".repeat(22000))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/devices").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slug":"invalid-spec","brand":"Apple","name":"参数校验","category":"phones","specs":{" ":"旧值"}}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Transactional
    void recalculatesExistingDevicesWhenOnlyBrandWindowChanges() throws Exception {
        String bearer = "Bearer " + loginAndGetToken("admin", "admin123", false);
        Long id = jdbcTemplate.queryForObject("SELECT id FROM brands WHERE name='真我'", Long.class);
        for (String month : List.of("2025-01", "2026-01")) {
            mockMvc.perform(put("/api/admin/brands/" + id).header("Authorization", bearer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"真我","parentName":"OPPO","effectiveFrom":"%s"}
                                    """.formatted(month)))
                    .andExpect(status().isOk());
            assertEquals(month.equals("2025-01") ? "OPPO" : "真我", jdbcTemplate.queryForObject(
                    "SELECT root_brand FROM devices WHERE slug='realme-gt8'", String.class));
            assertEquals("OPPO", jdbcTemplate.queryForObject(
                    "SELECT root_brand FROM devices WHERE slug='realme-pad-3'", String.class));
        }
    }

    private Long createBrandAndGetId(String adminToken, String jsonBody) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/admin/brands")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonBody))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asLong();
    }

    private Long createDeviceAndGetId(String adminToken, String jsonBody) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/admin/devices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonBody))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asLong();
    }

    private List<String> extractNames(MvcResult res, String arrayField) throws Exception {
        JsonNode arr = objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path(arrayField);
        List<String> names = new ArrayList<>();
        for (JsonNode item : arr) {
            names.add(item.path("name").asString());
        }
        return names;
    }

    private String loginAndGetToken(String username, String password, boolean rememberMe) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"rememberMe\":" + rememberMe + "}"))
                .andExpect(status().isOk())
                .andReturn();
        return trackToken(objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("token").asString());
    }

}
