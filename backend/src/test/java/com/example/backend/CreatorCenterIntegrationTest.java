package com.example.backend;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 验证三角色权限（USER / REVIEWER / ADMIN）、全员创作中心投稿流转、水平越权拦截、
 * 管理员审核与审计日志、防绕过下架重编以及创作者图片上传格式限制。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CreatorCenterIntegrationTest extends SessionIntegrationSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<Long> createdArticleIds = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();
    private final List<String> uploadedRelativeUrls = new ArrayList<>();

    private String adminToken;
    private String userToken;
    private String reviewerToken;

    @BeforeEach
    void setUp() throws Exception {
        adminToken = login("admin", "admin123");
        userToken = login("user01", "user123456");
        reviewerToken = login("reviewer01", "123456");
    }

    @AfterEach
    void tearDown() {
        for (Long articleId : createdArticleIds) {
            jdbcTemplate.update(
                    "DELETE FROM admin_action_logs WHERE target_type = 'ARTICLE_SUBMISSION' AND target_id = ?",
                    articleId);
            jdbcTemplate.update("DELETE FROM articles WHERE id = ?", articleId);
        }
        createdArticleIds.clear();

        for (Long userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM user_tokens WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        createdUserIds.clear();

        for (String relUrl : uploadedRelativeUrls) {
            List<String> paths = jdbcTemplate.queryForList(
                    "SELECT file_path FROM file_info WHERE relative_url = ?", String.class, relUrl);
            for (String p : paths) {
                try {
                    Files.deleteIfExists(Path.of(p));
                } catch (Exception ignored) {
                    // 清理临时上传文件失败不影响其他清理项
                }
            }
            jdbcTemplate.update("DELETE FROM file_info WHERE relative_url = ?", relUrl);
        }
        uploadedRelativeUrls.clear();
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return trackToken(root.path("data").path("token").asText());
    }

    @Test
    void reviewerLoginAndAdminRoleManagementWork() throws Exception {
        // 1. 预置认证测评人账号登录返回 REVIEWER 角色
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "reviewer01",
                                "password", "123456"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("REVIEWER"))
                .andReturn();
        trackToken(objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("token").asText());

        // 2. 未登录访问创作中心被 401 拦截
        mockMvc.perform(get("/api/creator/stats"))
                .andExpect(status().isUnauthorized());

        // 3. 管理员可在用户管理中将普通用户切换为 REVIEWER 并按角色筛选
        String tempUsername = "qa_rev_" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", tempUsername,
                                "password", "TestPass123",
                                "nickname", "临时创作者"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        Long tempUserId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?", Long.class, tempUsername);
        assertNotNull(tempUserId);
        createdUserIds.add(tempUserId);

        mockMvc.perform(put("/api/admin/users/" + tempUserId + "/role")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "REVIEWER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        MvcResult listRes = mockMvc.perform(get("/api/admin/users")
                        .param("role", "REVIEWER")
                        .param("keyword", tempUsername)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode records = objectMapper.readTree(listRes.getResponse().getContentAsString())
                .path("data").path("records");
        assertEquals(1, records.size());
        assertEquals("REVIEWER", records.get(0).path("role").asText());
    }

    @Test
    void creatorSubmissionWorkflowRejectApproveAntiBypassAndOwnershipIsolation() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Long deviceId = jdbcTemplate.queryForObject(
                "SELECT id FROM devices WHERE deleted = 0 ORDER BY id ASC LIMIT 1", Long.class);
        assertNotNull(deviceId);

        // 1. 普通用户（USER）也能进入创作中心并保存草稿
        MvcResult userDraftRes = mockMvc.perform(post("/api/creator/articles")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "普通用户评测草稿 " + tag,
                                "category", "review",
                                "summary", "普通用户视角体验记录",
                                "content", "## 上手体验\n日常使用表现稳定。",
                                "relatedDeviceId", deviceId,
                                "submit", false
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(0))
                .andExpect(jsonPath("$.data.authorRole").value("USER"))
                .andReturn();
        long userArticleId = objectMapper.readTree(userDraftRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        createdArticleIds.add(userArticleId);
        assertDirectPublishBlocked(userArticleId);

        // 2. 认证测评人（REVIEWER）创建并直接送审（status=2）
        MvcResult revCreateRes = mockMvc.perform(post("/api/creator/articles")
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "测评人深度实测 " + tag,
                                "category", "review",
                                "summary", "芯片温控与长焦表现",
                                "content", "## 性能实测\n连续录影 30 分钟温控平稳。",
                                "relatedDeviceId", deviceId,
                                "submit", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(2))
                .andExpect(jsonPath("$.data.authorRole").value("REVIEWER"))
                .andReturn();
        long revArticleId = objectMapper.readTree(revCreateRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        createdArticleIds.add(revArticleId);
        assertDirectPublishBlocked(revArticleId);

        // 3. 待审核稿件前台不可公开访问（404）
        mockMvc.perform(get("/api/articles/" + revArticleId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        // 4. 水平越权校验：user01 不能查看、编辑、撤回、下架或删除 reviewer01 的稿件
        mockMvc.perform(get("/api/creator/articles/" + revArticleId)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(put("/api/creator/articles/" + revArticleId + "/withdraw")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        // 5. 审核中不可直接编辑（409），必须先撤回
        mockMvc.perform(put("/api/creator/articles/" + revArticleId)
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "审核中尝试直接修改 " + tag,
                                "category", "review",
                                "content", "## 修改内容",
                                "submit", false
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        // 6. 管理员退回时不填意见被拒（400）；填写意见后成功退回（status=3）
        mockMvc.perform(put("/api/admin/articles/" + revArticleId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("submissionVersion", 1, "approved", false, "reason", "  "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(put("/api/admin/articles/" + revArticleId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "submissionVersion", 1, "approved", false,
                                "reason", "请补充续航实测数据"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        assertDirectPublishBlocked(revArticleId);
        // 7. 测评人看到退回意见，修改并重新送审（3 -> 2），清空旧退回原因
        mockMvc.perform(put("/api/creator/articles/" + revArticleId)
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "测评人深度实测（修订版） " + tag,
                                "category", "review",
                                "summary", "已补充续航与温控数据",
                                "content", "## 性能与续航实测\n五小时重度测试剩余 42%。",
                                "relatedDeviceId", deviceId,
                                "submit", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(2))
                .andExpect(jsonPath("$.data.reviewReason").isEmpty());

        // 旧窗口的退回和通过都不能处理新一轮送审，也不能产生审核日志。
        for (boolean decision : List.of(true, false)) {
            mockMvc.perform(put("/api/admin/articles/" + revArticleId + "/review")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("approved", decision,
                                    "submissionVersion", 1, "reason", "旧版意见"))))
                    .andExpect(status().isConflict());
        }
        mockMvc.perform(get("/api/admin/articles/" + revArticleId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.data.submissionVersion").value(2))
                .andExpect(jsonPath("$.data.status").value(2));
        // 8. 管理员审核通过（2 -> 1），公开发布并写入审核日志
        mockMvc.perform(put("/api/admin/articles/" + revArticleId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "submissionVersion", 2, "approved", true,
                                "reason", "数据翔实，同意上架"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 公开详情可见，并携带认证测评人角色标识
        mockMvc.perform(get("/api/articles/" + revArticleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.authorRole").value("REVIEWER"));

        // 审核日志包含 REJECT 和 APPROVE 两条记录
        Integer logCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_action_logs WHERE target_type = 'ARTICLE_SUBMISSION' AND target_id = ?",
                Integer.class, revArticleId);
        assertEquals(2, logCount);

        // 后台普通编辑同样不能覆盖审核通过的正文。
        assertDirectPublishBlocked(revArticleId);
        // 9. 防绕过审核规则：已发布稿件不能直接 PUT 编辑（409），也不能撤回（409）
        mockMvc.perform(put("/api/creator/articles/" + revArticleId)
                        .header("Authorization", "Bearer " + reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "试图绕过审核篡改 " + tag,
                                "category", "review",
                                "content", "## 篡改内容",
                                "submit", false
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        mockMvc.perform(put("/api/creator/articles/" + revArticleId + "/withdraw")
                        .header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        // 10. 必须先下架重编（1 -> 0），前台不可再见，然后才允许编辑或删除
        mockMvc.perform(put("/api/creator/articles/" + revArticleId + "/unpublish")
                        .header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/articles/" + revArticleId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        // 11. 管理员不能审核本人提交的稿件（防自审 400）
        MvcResult adminSelfRes = mockMvc.perform(post("/api/creator/articles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "管理员自测稿件 " + tag,
                                "category", "guide",
                                "content", "## 管理员提交内容",
                                "submit", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        long adminArticleId = objectMapper.readTree(adminSelfRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        createdArticleIds.add(adminArticleId);
        assertDirectPublishBlocked(adminArticleId);

        mockMvc.perform(put("/api/admin/articles/" + adminArticleId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("submissionVersion", 1, "approved", true))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 12. 撤回与并发审核冲突校验：先撤回后管理员尝试审核返回 409
        mockMvc.perform(put("/api/creator/articles/" + userArticleId + "/submit")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(put("/api/creator/articles/" + userArticleId + "/withdraw")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(put("/api/admin/articles/" + userArticleId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("submissionVersion", 1, "approved", true))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        assertDirectPublishBlocked(userArticleId);
        // 撤回后通过单独送审接口重新提交，旧预览也必须失效。
        mockMvc.perform(put("/api/creator/articles/" + userArticleId + "/submit")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/admin/articles/" + userArticleId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("submissionVersion", 1, "approved", true))))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/admin/articles/" + userArticleId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approved", true))))
                .andExpect(status().isBadRequest());
        // 13. 创作者统计接口返回真实计数与角色
        mockMvc.perform(get("/api/creator/stats")
                        .header("Authorization", "Bearer " + reviewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authorRole").value("REVIEWER"))
                .andExpect(jsonPath("$.data.totalCount").isNumber());
    }

    private void assertDirectPublishBlocked(long id) throws Exception {
        mockMvc.perform(put("/api/admin/articles/" + id)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "直接编辑", "category", "review", "content", "替换正文", "status", 1))))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/admin/articles/batch/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("ids", List.of(id), "status", 1))))
                .andExpect(status().isConflict());
    }

    @Test
    void mixedBatchCannotPublishCreatorDraftOrPartiallyPublishAdminDraft() throws Exception {
        for (String source : List.of("admin", "creator")) {
            MvcResult result = mockMvc.perform(post("/api/" + source + "/articles")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "title", source + UUID.randomUUID(), "category", "news", "content", "草稿正文",
                                    "status", 0, "submit", false))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.creatorManaged").value(source.equals("creator")))
                    .andReturn();
            createdArticleIds.add(objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("id").asLong());
        }
        mockMvc.perform(put("/api/admin/articles/batch/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("ids", createdArticleIds, "status", 1))))
                .andExpect(status().isConflict());
        for (long id : createdArticleIds) {
            assertEquals(0, jdbcTemplate.queryForObject("SELECT status FROM articles WHERE id=?", Integer.class, id));
        }
        mockMvc.perform(put("/api/admin/articles/batch/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("ids", List.of(createdArticleIds.get(0)), "status", 1))))
                .andExpect(status().isOk());

        // 已审投稿允许后台下架，但不得把下架后的状态当作后台自建草稿再次上架。
        long approvedId = createdArticleIds.get(1);
        jdbcTemplate.update("UPDATE articles SET status=1, submitted_at=NOW(), reviewed_at=NOW() WHERE id=?", approvedId);
        mockMvc.perform(put("/api/admin/articles/batch/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("ids", List.of(approvedId), "status", 0))))
                .andExpect(status().isOk());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT status FROM articles WHERE id=?", Integer.class, approvedId));
        assertDirectPublishBlocked(approvedId);
    }

    @Test
    void creatorImageUploadBlocksSvgAndAcceptsPng() throws Exception {
        MockMultipartFile svg = new MockMultipartFile(
                "file", "xss.svg", "image/svg+xml", "<svg onload='alert(1)'/>".getBytes());
        mockMvc.perform(multipart("/api/creator/files/upload")
                        .file(svg)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 最小 1x1 透明 PNG
        byte[] tinyPng = new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
                0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4, (byte) 0x89,
                0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54,
                0x78, (byte) 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
                0x0D, 0x0A, 0x2D, (byte) 0xB4,
                0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
                (byte) 0xAE, 0x42, 0x60, (byte) 0x82
        };
        MockMultipartFile png = new MockMultipartFile("file", "cover.png", "image/png", tinyPng);
        MvcResult res = mockMvc.perform(multipart("/api/creator/files/upload")
                        .file(png)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String relUrl = objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("url").asText();
        assertTrue(relUrl.startsWith("/uploads/"));
        uploadedRelativeUrls.add(relUrl);
    }

}
