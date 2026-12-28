package com.example.backend;

import com.example.backend.util.RedisUtils;
import com.example.backend.vo.DeviceDetailSpecsVO;
import com.example.backend.vo.DeviceDetailVO;
import com.example.backend.vo.DeviceSpecSectionVO;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceBrandCacheAndAdminIntegrationTest extends SessionIntegrationSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RedisUtils redisUtils;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @Transactional
    void uploadRollsBackBothFileAndRecord() throws Exception {
        String token = loginAndGetToken("admin", "admin123");
        MockMultipartFile file = new MockMultipartFile("file", "rollback.png", "image/png", new byte[]{1, 2});
        MvcResult response = mockMvc.perform(multipart("/api/admin/files/upload").file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(response.getResponse().getContentAsString()).path("data").path("fileId").asLong();
        Path path = Path.of(jdbcTemplate.queryForObject("SELECT file_path FROM file_info WHERE id = ?", String.class, id));
        try {
            assertTrue(Files.exists(path));
            // 服务已成功返回，外层事务仍可回滚；此时磁盘文件也应被撤销。
            TestTransaction.flagForRollback();
            TestTransaction.end();
            assertFalse(Files.exists(path));
            assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM file_info WHERE id = ?", Integer.class, id));
        } finally {
            Files.deleteIfExists(path);
        }
    }

    @Test
    @Transactional
    void invalidListingFiltersAreRejectedBeforeQuery() throws Exception {
        String auth = "Bearer " + loginAndGetToken("admin", "admin123");
        for (String path : new String[]{"/api/articles", "/api/admin/articles", "/api/admin/brands",
                "/api/admin/users", "/api/user/favorites"}) {
            for (String query : new String[]{"pageNum=0", "pageSize=101", "pageSize=abc"}) {
                mockMvc.perform(get(path + "?" + query).header("Authorization", auth))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
            }
        }
        for (String path : new String[]{"/api/admin/users?role=OTHER", "/api/admin/users?status=2",
                "/api/articles?orderBy=id", "/api/articles?category=other",
                "/api/admin/articles?category=other", "/api/admin/articles?status=-1"}) {
            mockMvc.perform(get(path).header("Authorization", auth))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        }
        mockMvc.perform(get("/api/admin/brands").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pageSize").value(100));
        mockMvc.perform(get("/api/articles?orderBy=viewCount").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pageSize").value(20));
        mockMvc.perform(multipart("/api/admin/files/upload").header("Authorization", auth))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/uploads/absent-" + System.nanoTime() + ".png"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void categoryStatsBrandTreeParentChildFilteringAndOrderByGuard() throws Exception {
        MvcResult statsRes = mockMvc.perform(get("/api/devices/stats/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(7))
                .andReturn();
        JsonNode statsData = objectMapper.readTree(statsRes.getResponse().getContentAsString()).path("data");
        long total = 0;
        for (JsonNode item : statsData) {
            total += item.path("count").asLong();
        }
        assertEquals(2590L, total);
        assertNotNull(redisUtils.get("device:stats:category"));

        mockMvc.perform(get("/api/brands/tree"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].name").value("华为"))
                .andExpect(jsonPath("$.data[0].deviceCount").value(234))
                .andExpect(jsonPath("$.data[0].logo").value("/images/brands/huawei.png"));

        mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"brand\":\"华为\",\"includeSubBrands\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(234));

        mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"brand\":\"华为\",\"includeSubBrands\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(221));

        mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"brand\":\"OPPO\",\"includeSubBrands\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(177));

        mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"orderBy\":\"priceValue\",\"isAsc\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].priceValue").isNumber());

        mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10,\"orderBy\":\"name; DROP TABLE devices\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @Transactional
    void deviceDetailCompareFavoritesAndHotListWorkEndToEnd() throws Exception {
        MvcResult detailRes = mockMvc.perform(get("/api/devices/apple-iphone-16"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.slug").value("apple-iphone-16"))
                .andExpect(jsonPath("$.data.image").value("/images/phones/apple-iphone-16.jpg"))
                .andExpect(jsonPath("$.data.specs").isMap())
                .andExpect(jsonPath("$.data.skus").isArray())
                .andExpect(jsonPath("$.data.skus.length()").value(3))
                .andExpect(jsonPath("$.data.skus[0].label").value("8GB+128GB"))
                .andExpect(jsonPath("$.data.skus[0].priceValue").value(5999))
                .andReturn();
        Long phone1Id = objectMapper.readTree(detailRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        assertNotNull(redisUtils.get("device:slug:apple-iphone-16"));

        mockMvc.perform(get("/api/devices/nonexistent-device-slug-404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        mockMvc.perform(get("/api/devices/hot").param("category", "phones").param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5));

        Long phone2Id = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE slug = 'apple-iphone-16-pro' AND deleted = 0", Long.class);
        Long laptopId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE category = 'laptops' AND deleted = 0 LIMIT 1", Long.class);

        mockMvc.perform(get("/api/devices/compare").param("ids", String.valueOf(phone1Id)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/api/devices/compare").param("ids", phone1Id + "," + laptopId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/api/devices/compare").param("ids", phone1Id + "," + phone2Id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value("phones"))
                .andExpect(jsonPath("$.data.devices.length()").value(2))
                .andExpect(jsonPath("$.data.devices[0].skus.length()").value(3))
                .andExpect(jsonPath("$.data.specKeys").isArray());

        // 事务结束时回滚，已有收藏和排序时间均保持原样。
        jdbcTemplate.update("DELETE FROM user_favorites WHERE user_id = (SELECT id FROM users WHERE username = 'user01')");
        String userToken = loginAndGetToken("user01", "user123456");
        mockMvc.perform(post("/api/user/favorites/" + phone1Id)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true));

        mockMvc.perform(post("/api/user/favorites/" + phone1Id)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true));

        mockMvc.perform(get("/api/user/favorites/check/" + phone1Id)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true));

        mockMvc.perform(get("/api/user/favorites")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        mockMvc.perform(delete("/api/user/favorites/" + phone1Id)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(false));

        mockMvc.perform(post("/api/user/favorites/" + phone1Id)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true));
    }

    @Test
    void adminCrudCacheInvalidationSoftDeleteConflictUploadDraftAndSafeFlush() throws Exception {
        String adminToken = loginAndGetToken("admin", "admin123");
        String suffix = String.valueOf(System.currentTimeMillis());
        String slug1 = "it-device-a-" + suffix;
        String slug2 = "it-device-b-" + suffix;
        Long createdDeviceId = null;
        Long createdArticleId = null;
        Long createdFileId = null;
        Path uploadedFilePath = null;

        try {
            mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"hot\",\"category\":\"phones\",\"brand\":\"Apple\",\"name\":\"Reserved Slug Phone\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));

            MvcResult createRes = mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"" + slug1 + "\",\"category\":\"phones\",\"brand\":\"Redmi\",\"name\":\"IT Test Phone " + suffix + "\",\"released\":\"2026-11\",\"summary\":\"集成测试机型\",\"specs\":{\"处理器\":\"高通 骁龙 8 Gen 3\"},\"skus\":[{\"ram\":\"12GB\",\"rom\":\"256GB\",\"priceValue\":2999},{\"ram\":\"16GB\",\"rom\":\"512GB\",\"priceValue\":3499}],\"image\":\"images/phones/apple-iphone-16.jpg\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.parentBrand").value("小米"))
                    .andExpect(jsonPath("$.data.rootBrand").value("小米"))
                    .andExpect(jsonPath("$.data.priceValue").value(2999))
                    .andExpect(jsonPath("$.data.price").value("¥2999 起"))
                    .andExpect(jsonPath("$.data.skus.length()").value(2))
                    .andExpect(jsonPath("$.data.skus[0].label").value("12GB+256GB"))
                    .andReturn();
            createdDeviceId = objectMapper.readTree(createRes.getResponse().getContentAsString())
                    .path("data").path("id").asLong();

            mockMvc.perform(get("/api/devices/" + slug1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.priceValue").value(2999))
                    .andExpect(jsonPath("$.data.skus.length()").value(2));
            assertNotNull(redisUtils.get("device:slug:" + slug1));

            mockMvc.perform(put("/api/admin/devices/" + createdDeviceId)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"editVersion\":0,\"slug\":\"" + slug2 + "\",\"category\":\"phones\",\"brand\":\"Redmi\",\"name\":\"IT Test Phone Updated " + suffix + "\",\"released\":\"2026-12\",\"price\":\"¥2799 起\",\"priceValue\":2799,\"summary\":\"已调价\",\"specs\":{\"处理器\":\"高通 骁龙 8 Gen 3\",\"屏幕\":\"6.7英寸\"},\"skus\":[{\"ram\":\"12GB\",\"rom\":\"256GB\",\"price\":\"¥2799\",\"priceValue\":2799}],\"image\":\"/images/phones/apple-iphone-16.jpg\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.slug").value(slug2))
                    .andExpect(jsonPath("$.data.priceValue").value(2799))
                    .andExpect(jsonPath("$.data.skus.length()").value(1));

            assertNull(redisUtils.get("device:slug:" + slug1));
            mockMvc.perform(get("/api/devices/" + slug1))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value(404));
            mockMvc.perform(get("/api/devices/" + slug2))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.priceValue").value(2799));

            mockMvc.perform(delete("/api/admin/devices/" + createdDeviceId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/devices/" + slug2))
                    .andExpect(status().isNotFound());

            mockMvc.perform(post("/api/admin/devices")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"slug\":\"" + slug2 + "\",\"category\":\"phones\",\"brand\":\"Redmi\",\"name\":\"Another Name " + suffix + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));

            MockMultipartFile badFile = new MockMultipartFile("file", "evil.exe", "application/octet-stream", "abc".getBytes());
            mockMvc.perform(multipart("/api/admin/files/upload")
                            .file(badFile)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));

            MockMultipartFile goodFile = new MockMultipartFile("file", "sample.png", "image/png", new byte[]{1, 2, 3, 4});
            MvcResult uploadRes = mockMvc.perform(multipart("/api/admin/files/upload")
                            .file(goodFile)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.url").isString())
                    .andReturn();
            JsonNode uploadData = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).path("data");
            createdFileId = uploadData.path("fileId").asLong();
            String filePathStr = jdbcTemplate.queryForObject("SELECT file_path FROM file_info WHERE id = ?", String.class, createdFileId);
            uploadedFilePath = Paths.get(filePathStr);
            assertTrue(Files.exists(uploadedFilePath));

            MvcResult draftRes = mockMvc.perform(post("/api/admin/articles")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"草稿测试" + suffix + "\",\"category\":\"review\",\"summary\":\"草稿\",\"content\":\"正文内容\",\"status\":0}"))
                    .andExpect(status().isOk())
                    .andReturn();
            createdArticleId = objectMapper.readTree(draftRes.getResponse().getContentAsString())
                    .path("data").path("id").asLong();

            mockMvc.perform(get("/api/articles/" + createdArticleId))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value(404));

            mockMvc.perform(get("/api/articles/" + createdArticleId)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value(0));

            String sentinelKey = "unrelated:keep:" + suffix;
            redisUtils.set(sentinelKey, "alive", 60, TimeUnit.SECONDS);
            mockMvc.perform(get("/api/admin/dashboard")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalDevices").value(2590));

            mockMvc.perform(delete("/api/admin/cache/flush")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            assertEquals("alive", redisUtils.get(sentinelKey));
            redisUtils.delete(sentinelKey);
        } finally {
            if (createdDeviceId != null) {
                jdbcTemplate.update("DELETE FROM device_skus WHERE device_id = ?", createdDeviceId);
                jdbcTemplate.update("DELETE FROM devices WHERE id = ?", createdDeviceId);
            }
            if (createdArticleId != null) {
                jdbcTemplate.update("DELETE FROM articles WHERE id = ?", createdArticleId);
            }
            if (createdFileId != null) {
                jdbcTemplate.update("DELETE FROM file_info WHERE id = ?", createdFileId);
            }
            if (uploadedFilePath != null) {
                Files.deleteIfExists(uploadedFilePath);
            }
        }
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return trackToken(objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("token").asString());
    }

    @Test
    void detailSpecsOfficialReferenceUnmatchedCompareAndCacheRoundTrip() throws Exception {
        String officialSlug = "apple-iphone-16-pro";
        String referenceSlug = "redmi-k80-pro";
        String unmatchedSlug = "nothing-phone-3";
        Long officialId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE slug = ? AND deleted = 0", Long.class, officialSlug);
        Long referenceId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE slug = ? AND deleted = 0", Long.class, referenceSlug);
        Long unmatchedId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE slug = ? AND deleted = 0", Long.class, unmatchedSlug);
        for (String slug : new String[]{officialSlug, referenceSlug, unmatchedSlug}) {
            redisUtils.delete("device:slug:" + slug);
        }
        for (Long id : new Long[]{officialId, referenceId, unmatchedId}) {
            redisUtils.delete("device:id:" + id);
        }

        // 1. 官方规格机型：详情返回完整分组、官方来源与链接，核心摘要 specs 保持原样。
        MvcResult officialRes = mockMvc.perform(get("/api/devices/" + officialSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.slug").value(officialSlug))
                .andExpect(jsonPath("$.data.detailSpecs.sourceType").value("official"))
                .andExpect(jsonPath("$.data.detailSpecs.sourceLabel").value("Apple 官方规格"))
                .andExpect(jsonPath("$.data.detailSpecs.sourceUrl").isNotEmpty())
                .andExpect(jsonPath("$.data.detailSpecs.sections").isArray())
                .andReturn();
        JsonNode officialData = objectMapper.readTree(officialRes.getResponse().getContentAsString()).path("data");
        JsonNode officialDetailSpecs = officialData.path("detailSpecs");
        assertTrue(officialDetailSpecs.path("sections").size() > 0);
        assertTrue(officialDetailSpecs.path("sourceUrl").asString().startsWith("https://"));
        assertFalse(officialDetailSpecs.toString().toLowerCase(Locale.ROOT).contains("zol"));
        assertTrue(officialData.path("specs").size() >= 4 && officialData.path("specs").size() <= 5);

        // 2. Redis 缓存写入后可直接还原带嵌套 detailSpecs 的 VO，第二次请求命中缓存仍完整。
        Object cachedRaw = redisUtils.get("device:slug:" + officialSlug);
        assertNotNull(cachedRaw);
        assertTrue(cachedRaw instanceof DeviceDetailVO);
        DeviceDetailVO cachedDetail = (DeviceDetailVO) cachedRaw;
        DeviceDetailSpecsVO cachedSpecs = cachedDetail.getDetailSpecs();
        assertNotNull(cachedSpecs);
        assertEquals("official", cachedSpecs.getSourceType());
        assertNotNull(cachedSpecs.getSections());
        assertFalse(cachedSpecs.getSections().isEmpty());
        DeviceSpecSectionVO firstCachedSection = cachedSpecs.getSections().get(0);
        assertNotNull(firstCachedSection.getTitle());
        assertNotNull(firstCachedSection.getItems());
        assertFalse(firstCachedSection.getItems().isEmpty());
        assertNotNull(firstCachedSection.getItems().get(0).getLabel());
        assertNotNull(firstCachedSection.getItems().get(0).getValue());
        mockMvc.perform(get("/api/devices/" + officialSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.detailSpecs.sourceLabel").value("Apple 官方规格"))
                .andExpect(jsonPath("$.data.detailSpecs.sections[0].title").isNotEmpty());

        // 3. 参数库参考机型：链接为空、来源统一，且营销尾巴与保修噪音已清除。
        MvcResult referenceRes = mockMvc.perform(get("/api/devices/" + referenceSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.detailSpecs.sourceType").value("reference"))
                .andExpect(jsonPath("$.data.detailSpecs.sourceLabel").value("参数库参考"))
                .andExpect(jsonPath("$.data.detailSpecs.sourceUrl").value(""))
                .andReturn();
        JsonNode referenceData = objectMapper.readTree(referenceRes.getResponse().getContentAsString()).path("data");
        JsonNode referenceDetailSpecs = referenceData.path("detailSpecs");
        assertTrue(referenceDetailSpecs.path("sections").size() > 0);
        String referenceJson = referenceDetailSpecs.toString();
        String referenceLower = referenceJson.toLowerCase(Locale.ROOT);
        assertFalse(referenceLower.contains("zol"));
        assertFalse(referenceLower.contains("中关村在线"));
        assertFalse(referenceJson.contains("游戏运行流畅"));
        assertFalse(referenceJson.contains("日常使用流畅"));
        assertFalse(referenceJson.contains("流畅运行"));
        assertFalse(referenceJson.contains("万张照片"));
        assertFalse(referenceJson.contains("万首歌曲"));
        for (JsonNode section : referenceDetailSpecs.path("sections")) {
            assertFalse(section.path("title").asString().contains("保修"));
            for (JsonNode item : section.path("items")) {
                String label = item.path("label").asString();
                assertFalse(label.contains("保修") || label.contains("质保") || label.contains("客服电话"));
                assertFalse(label.toLowerCase(Locale.ROOT).contains("warranty"));
            }
        }

        // 4. 未匹配机型：主流程 200，detailSpecs 为 null，核心摘要保持可用。
        MvcResult unmatchedRes = mockMvc.perform(get("/api/devices/" + unmatchedSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.slug").value(unmatchedSlug))
                .andReturn();
        JsonNode unmatchedData = objectMapper.readTree(unmatchedRes.getResponse().getContentAsString()).path("data");
        assertTrue(unmatchedData.path("detailSpecs").isMissingNode() || unmatchedData.path("detailSpecs").isNull());
        assertTrue(unmatchedData.path("specs").size() >= 4);

        // 5. 对比接口不携带大体积 detailSpecs，specKeys 仍由核心摘要 specs 的并集生成，缓存对象不被原地修改。
        Object cachedBeforeCompare = redisUtils.get("device:slug:" + officialSlug);
        assertTrue(cachedBeforeCompare instanceof DeviceDetailVO);
        assertNotNull(((DeviceDetailVO) cachedBeforeCompare).getDetailSpecs());
        MvcResult compareRes = mockMvc.perform(get("/api/devices/compare")
                        .param("ids", officialId + "," + referenceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value("phones"))
                .andExpect(jsonPath("$.data.devices.length()").value(2))
                .andExpect(jsonPath("$.data.specKeys").isArray())
                .andReturn();
        JsonNode compareData = objectMapper.readTree(compareRes.getResponse().getContentAsString()).path("data");
        Set<String> expectedSpecKeys = new LinkedHashSet<>();
        expectedSpecKeys.addAll(officialData.path("specs").propertyNames());
        expectedSpecKeys.addAll(referenceData.path("specs").propertyNames());
        Set<String> actualSpecKeys = new LinkedHashSet<>();
        for (JsonNode key : compareData.path("specKeys")) {
            actualSpecKeys.add(key.asString());
        }
        assertEquals(expectedSpecKeys, actualSpecKeys);
        for (JsonNode comparedDevice : compareData.path("devices")) {
            assertTrue(comparedDevice.path("detailSpecs").isMissingNode() || comparedDevice.path("detailSpecs").isNull());
        }
        Object cachedAfterCompare = redisUtils.get("device:slug:" + officialSlug);
        assertTrue(cachedAfterCompare instanceof DeviceDetailVO);
        assertNotNull(((DeviceDetailVO) cachedAfterCompare).getDetailSpecs());
        mockMvc.perform(get("/api/devices/" + officialSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.detailSpecs.sections").isArray());

        // 6. 列表接口仍只返回 4 条以内的核心摘要，不携带 detailSpecs，避免体积膨胀。
        MvcResult pageRes = mockMvc.perform(post("/api/devices/page")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageNum\":1,\"pageSize\":10}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode records = objectMapper.readTree(pageRes.getResponse().getContentAsString())
                .path("data").path("records");
        assertTrue(records.size() > 0);
        for (JsonNode record : records) {
            assertTrue(record.path("detailSpecs").isMissingNode());
            assertTrue(record.path("specs").size() <= 4);
        }
    }

}
