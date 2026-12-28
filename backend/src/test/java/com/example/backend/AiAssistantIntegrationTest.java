package com.example.backend;

import com.example.backend.config.AiProperties;
import com.example.backend.mapper.DeviceCorrectionMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.UserFavoriteMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.mapper.AiKnowledgeDocMapper;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.service.impl.AiKnowledgeServiceImpl;
import java.util.Optional;
import com.example.backend.service.AiMemoryService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.ArticleService;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.FavoriteService;
import com.example.backend.service.ai.AiSiteTools;
import com.example.backend.service.ai.AiToolContext;
import com.example.backend.util.RedisUtils;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 全站 AI 助手集成测试：严格隔离测试 Redis 键、磁盘向量索引目录、事务审计及临时用户/设备夹具，
 * 绝不改写或清理已有账号的真实收藏或共享设备热度。
 */
@SpringBootTest(properties = {"app.ai.openai.api-key=sk-mock-it-key", "app.ai.rate-limit-per-minute=1"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiAssistantIntegrationTest extends SessionIntegrationSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private RedisUtils redisUtils;
    @Autowired private RedisTemplate<String, Object> redisTemplate;
    @Autowired private AiProperties aiProperties;
    @Autowired private ArticleMapper articleMapper;
    @Autowired private AiKnowledgeDocMapper knowledgeDocs;
    @Autowired private AiProviderService aiProviderService;
    @Autowired private AiMemoryService memoryService;
    @Autowired private AiKnowledgeService knowledgeService;
    @Autowired private ArticleService articleService;
    @Autowired private DeviceService deviceService;
    @Autowired private FavoriteService favoriteService;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private DeviceMapper deviceMapper;
    @Autowired private BrandService brandService;
    @Autowired private UserFavoriteMapper favoriteMapper;
    @Autowired private DeviceCorrectionMapper correctionMapper;

    @MockitoBean(name = "openAiChatModel")
    private ChatModel openAiChatModel;

    @MockitoBean(name = "ollamaChatModel")
    private ChatModel ollamaChatModel;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private String adminToken;
    private String userToken;
    private Long user01Id;
    private final String visitorId = "vis_" + UUID.randomUUID();
    private final String conversationId = "conv_" + UUID.randomUUID();
    private Long switchAuditId;

    @BeforeEach
    void setUp() throws Exception {
        assertTrue(aiProperties.getProviderRedisKey().startsWith("ai:it:provider:"));
        assertTrue(aiProperties.getVectorStorePath().startsWith("target/test-ai/"),
                "集成测试向量索引必须隔离至 target/test-ai/，避免触碰正式索引");
        adminToken = login("admin", "admin123");
        userToken = login("user01", "user123456");
        user01Id = jdbcTemplate.queryForObject("SELECT id FROM users WHERE username='user01'", Long.class);
        assertNotNull(user01Id);
    }

    @AfterEach
    void tearDown() {
        if (switchAuditId != null) {
            jdbcTemplate.update("DELETE FROM admin_action_logs WHERE id=? AND target_type='AI_CONFIG' AND action='SWITCH_PROVIDER'", switchAuditId);
        }
        if (user01Id != null) {
            memoryService.clear("u:" + user01Id, conversationId);
            redisUtils.delete("ai:rate:u:" + user01Id);
        }
        memoryService.clear("g:" + visitorId, conversationId);
        memoryService.clear("ip:" + visitorId, conversationId);
        redisUtils.delete("ai:rate:ip:" + visitorId);
        String key = aiProperties.getProviderRedisKey();
        if (key.startsWith("ai:it:provider:")) {
            redisUtils.delete(List.of(key, key + ":ver"));
        }
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return trackToken(objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("token").asText());
    }

    @Test
    @Transactional
    void adminEndpointsEnforceRoleAndSwitchProviderWithAtomicVersionedNoTtlKey() throws Exception {
        mockMvc.perform(get("/api/ai/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.activeProvider").isString());

        mockMvc.perform(get("/api/admin/ai/config"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/ai/provider")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"ollama\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeProvider").value("openai"));

        jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID(0)", Long.class);
        mockMvc.perform(put("/api/admin/ai/provider")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"ollama\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeProvider").value("ollama"));

        Long insertedId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        assertNotNull(insertedId);
        assertTrue(insertedId > 0);
        assertNull(redisUtils.get(aiProperties.getProviderRedisKey()));
        switchAuditId = insertedId;
        TestTransaction.flagForCommit();
        TestTransaction.end();

        String key = aiProperties.getProviderRedisKey();
        assertEquals("ollama", redisUtils.get(key));
        assertEquals(-1L, redisTemplate.getExpire(key));
        assertEquals(-1L, redisTemplate.getExpire(key + ":ver"));
        assertEquals("openai -> ollama", jdbcTemplate.queryForObject(
                "SELECT reason FROM admin_action_logs WHERE id=? AND target_type='AI_CONFIG' AND action='SWITCH_PROVIDER'",
                String.class, switchAuditId));

        mockMvc.perform(put("/api/admin/ai/provider")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"unknown\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @Transactional
    void adminRebuildKnowledgeRecordsExactAuditRowAndRollsBackCleanly() throws Exception {
        jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID(0)", Long.class);
        mockMvc.perform(post("/api/admin/ai/rag/rebuild")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.documentCount").isNumber());

        Long insertedId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        assertNotNull(insertedId);
        assertTrue(insertedId > 0, "重建知识库应在本连接事务内生成 REBUILD_RAG 审计记录");
        String action = jdbcTemplate.queryForObject(
                "SELECT action FROM admin_action_logs WHERE id = ? AND target_type = 'AI_CONFIG'",
                String.class, insertedId);
        assertEquals("REBUILD_RAG", action);
    }

    /**
     * 使用完全独立的临时用户与临时设备验证：
     * 1) 抢先收藏、正向/逆向 ABA 双向 CAS；
     * 2) 真实双事务并发加锁与当前读（仅一次 changed=true 与一次 +3 热度）；
     * 3) 事务回滚时收藏记录与 MySQL 持久化版本号同步回滚，且版本不受 Redis 清空/中断影响；
     * 4) 夹具准备与清理全量纳入 try...finally，准备失败也不会遗留测试数据。
     */
    @Test
    void crossTabBidirectionalFavoriteCasUsesIsolatedFixtureWithRealDualTxConcurrency() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String tempUsername = "it_fav_" + suffix;
        String tempPassword = "UserPass123!";
        String tempSlug = "it-fav-dev-" + suffix;
        Long tempUserId = null;
        Long tempDeviceId = null;

        try {
            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "username", tempUsername,
                                    "password", tempPassword,
                                    "nickname", "临时收藏测试用户"
                            ))))
                    .andExpect(status().isOk());
            tempUserId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, tempUsername);
            jdbcTemplate.update(
                    "INSERT INTO devices(slug, category, brand, root_brand, name, released, price, price_value, summary, specs, deleted) "
                            + "VALUES (?, 'phones', 'Apple', 'Apple', ?, '2026-11', '¥4999', 4999, '独立收藏夹具', JSON_OBJECT(), 0)",
                    tempSlug, "Test Phone " + suffix
            );
            tempDeviceId = jdbcTemplate.queryForObject("SELECT id FROM devices WHERE slug = ?", Long.class, tempSlug);
            assertNotNull(tempUserId);
            assertNotNull(tempDeviceId);

            String tempToken = login(tempUsername, tempPassword);

            // 1. 真实双事务并发收藏：两个线程同时发起 addFavorite，经设备行锁+版本锁+当前读串行化，恰好 1 次 changed=true、version=1、热度=+3
            final Long deviceIdFinal = tempDeviceId;
            CyclicBarrier barrier = new CyclicBarrier(2);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                var task1 = CompletableFuture.supplyAsync(() -> runAddFavoriteAsUser(tempUsername, deviceIdFinal, barrier), pool);
                var task2 = CompletableFuture.supplyAsync(() -> runAddFavoriteAsUser(tempUsername, deviceIdFinal, barrier), pool);
                FavoriteService.FavoriteStateResult r1 = task1.get(10, TimeUnit.SECONDS);
                FavoriteService.FavoriteStateResult r2 = task2.get(10, TimeUnit.SECONDS);
                assertTrue(r1.changed() ^ r2.changed(), "双事务并发首次收藏应恰好有且仅有一次实际写入");
                assertEquals(1L, Math.max(r1.version(), r2.version()));
                assertEquals(3.0, redisUtils.zScore("device:hot:all", deviceIdFinal.toString()));
            } finally {
                pool.shutdownNow();
            }

            // 2. 校验事务回滚时，MySQL 收藏表与 user_favorite_versions 版本号同步回滚
            Long versionBeforeRollback = jdbcTemplate.queryForObject(
                    "SELECT version FROM user_favorite_versions WHERE user_id = ? AND device_id = ?",
                    Long.class, tempUserId, tempDeviceId);
            assertEquals(1L, versionBeforeRollback);
            try {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(tempUsername, null, List.of(new SimpleGrantedAuthority("ROLE_USER")))
                );
                transactionTemplate.executeWithoutResult(status -> {
                    FavoriteService.FavoriteStateResult removed = favoriteService.removeFavorite(deviceIdFinal, null, null);
                    assertTrue(removed.changed());
                    assertEquals(2L, removed.version());
                    status.setRollbackOnly();
                });
            } finally {
                SecurityContextHolder.clearContext();
            }
            Long versionAfterRollback = jdbcTemplate.queryForObject(
                    "SELECT version FROM user_favorite_versions WHERE user_id = ? AND device_id = ?",
                    Long.class, tempUserId, tempDeviceId);
            assertEquals(1L, versionAfterRollback, "数据库事务回滚时收藏持久化版本号也必须同步回滚");

            // 3. 收藏撤销 ABA：取出当前 favId1/ver1 -> 页面 B 取消并重收藏生成新主键 favId2 & ver3 -> 携带旧 favId1/ver1 撤销冲突拦截
            MvcResult initialCheck = mockMvc.perform(get("/api/user/favorites/check/" + tempDeviceId)
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andReturn();
            long favId1 = objectMapper.readTree(initialCheck.getResponse().getContentAsString()).path("data").path("favoriteId").asLong();
            long ver1 = objectMapper.readTree(initialCheck.getResponse().getContentAsString()).path("data").path("version").asLong();

            mockMvc.perform(delete("/api/user/favorites/" + tempDeviceId)
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk());
            MvcResult add2 = mockMvc.perform(post("/api/user/favorites/" + tempDeviceId)
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andReturn();
            long favId2 = objectMapper.readTree(add2.getResponse().getContentAsString()).path("data").path("favoriteId").asLong();
            long ver3 = objectMapper.readTree(add2.getResponse().getContentAsString()).path("data").path("version").asLong();
            assertNotEquals(favId1, favId2);
            assertEquals(3L, ver3);

            mockMvc.perform(delete("/api/user/favorites/" + tempDeviceId)
                            .param("expectedFavoriteId", String.valueOf(favId1))
                            .param("expectedVersion", String.valueOf(ver1))
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.favorited").value(true))
                    .andExpect(jsonPath("$.data.favoriteId").value(favId2))
                    .andExpect(jsonPath("$.data.changed").value(false))
                    .andExpect(jsonPath("$.data.conflict").value(true));

            // 4. 取消收藏双向 ABA（版本持久化在 MySQL，完全独立于 Redis）：
            MvcResult unfavA = mockMvc.perform(delete("/api/user/favorites/" + tempDeviceId)
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.favorited").value(false))
                    .andExpect(jsonPath("$.data.changed").value(true))
                    .andReturn();
            long verAfterUnfavA = objectMapper.readTree(unfavA.getResponse().getContentAsString()).path("data").path("version").asLong();

            mockMvc.perform(post("/api/user/favorites/" + tempDeviceId)
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk());
            mockMvc.perform(delete("/api/user/favorites/" + tempDeviceId)
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/user/favorites/" + tempDeviceId)
                            .param("onlyIfAbsent", "true")
                            .param("expectedVersion", String.valueOf(verAfterUnfavA))
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.favorited").value(false))
                    .andExpect(jsonPath("$.data.changed").value(false))
                    .andExpect(jsonPath("$.data.conflict").value(true));

            // 5. 未冲突时双向撤销均正常通过
            MvcResult checkNow = mockMvc.perform(get("/api/user/favorites/check/" + tempDeviceId)
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andReturn();
            long latestVer = objectMapper.readTree(checkNow.getResponse().getContentAsString()).path("data").path("version").asLong();

            MvcResult restored = mockMvc.perform(post("/api/user/favorites/" + tempDeviceId)
                            .param("onlyIfAbsent", "true")
                            .param("expectedVersion", String.valueOf(latestVer))
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.favorited").value(true))
                    .andExpect(jsonPath("$.data.changed").value(true))
                    .andExpect(jsonPath("$.data.conflict").value(false))
                    .andReturn();
            long restoredId = objectMapper.readTree(restored.getResponse().getContentAsString()).path("data").path("favoriteId").asLong();
            long restoredVer = objectMapper.readTree(restored.getResponse().getContentAsString()).path("data").path("version").asLong();

            mockMvc.perform(delete("/api/user/favorites/" + tempDeviceId)
                            .param("expectedFavoriteId", String.valueOf(restoredId))
                            .param("expectedVersion", String.valueOf(restoredVer))
                            .header("Authorization", "Bearer " + tempToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.favorited").value(false))
                    .andExpect(jsonPath("$.data.changed").value(true))
                    .andExpect(jsonPath("$.data.conflict").value(false));
        } finally {
            if (tempUserId == null) {
                List<Long> uids = jdbcTemplate.queryForList("SELECT id FROM users WHERE username = ?", Long.class, tempUsername);
                if (!uids.isEmpty()) tempUserId = uids.get(0);
            }
            if (tempDeviceId == null) {
                List<Long> dids = jdbcTemplate.queryForList("SELECT id FROM devices WHERE slug = ?", Long.class, tempSlug);
                if (!dids.isEmpty()) tempDeviceId = dids.get(0);
            }
            if (tempUserId != null || tempDeviceId != null) {
                long uid = tempUserId != null ? tempUserId : -1L;
                long did = tempDeviceId != null ? tempDeviceId : -1L;
                jdbcTemplate.update("DELETE FROM user_favorite_versions WHERE user_id = ? OR device_id = ?", uid, did);
                jdbcTemplate.update("DELETE FROM user_favorites WHERE user_id = ? OR device_id = ?", uid, did);
            }
            if (tempDeviceId != null) {
                jdbcTemplate.update("DELETE FROM devices WHERE id = ?", tempDeviceId);
                String member = tempDeviceId.toString();
                redisUtils.zRemove("device:hot:all", member);
                redisUtils.zRemove("device:hot:phones", member);
            }
            if (tempUserId != null) {
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", tempUserId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", tempUserId);
            }
        }
    }

    private FavoriteService.FavoriteStateResult runAddFavoriteAsUser(String username, Long deviceId, CyclicBarrier barrier) {
        try {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(username, null, List.of(new SimpleGrantedAuthority("ROLE_USER")))
            );
            barrier.await(5, TimeUnit.SECONDS);
            return favoriteService.addFavorite(deviceId, false, null);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void sseChatStreamsCardsActionsEnrichesCompareContextAndIsolatesMemoryByProvider() throws Exception {
        List<Map<String, Object>> samplePhones = jdbcTemplate.queryForList(
                "SELECT id, slug, name FROM devices WHERE deleted=0 AND category='phones' ORDER BY id LIMIT 2");
        assertEquals(2, samplePhones.size());
        Long dev1Id = ((Number) samplePhones.get(0).get("id")).longValue();
        Long dev2Id = ((Number) samplePhones.get(1).get("id")).longValue();
        String dev1Slug = String.valueOf(samplePhones.get(0).get("slug"));
        String dev1Name = String.valueOf(samplePhones.get(0).get("name"));
        String dev2Name = String.valueOf(samplePhones.get(1).get("name"));

        Double beforeHeat1 = redisUtils.zScore("device:hot:all", dev1Id.toString());
        Double beforeHeat2 = redisUtils.zScore("device:hot:all", dev2Id.toString());

        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        when(openAiChatModel.getDefaultOptions()).thenReturn(ToolCallingChatOptions.builder().build());
        when(openAiChatModel.getOptions()).thenReturn(ToolCallingChatOptions.builder().build());
        when(openAiChatModel.stream(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            capturedPrompt.set(prompt.getContents());
            if (prompt.getOptions() instanceof ToolCallingChatOptions toolOptions) {
                for (ToolCallback callback : toolOptions.getToolCallbacks()) {
                    if ("proposeUserAction".equals(callback.getToolDefinition().name())) {
                        callback.call(objectMapper.writeValueAsString(Map.of(
                                "actionType", "FAVORITE_DEVICE",
                                "deviceSlugsOrNames", dev1Slug,
                                "reason", "符合需求"
                        )));
                    }
                }
            }
            return Flux.just(
                    new ChatResponse(List.of(new Generation(new AssistantMessage("推荐优先看 ")))),
                    new ChatResponse(List.of(new Generation(new AssistantMessage(dev1Name))))
            );
        });

        // 未登录直接调用流式对话与会话清空接口必须被拦截为 401
        mockMvc.perform(post("/api/ai/chat/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chatRequest("推荐手机")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/ai/conversations/{conversationId}", conversationId)
                        .param("visitorId", visitorId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/ai/chat/stream")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chatRequest("")))
                .andExpect(status().isBadRequest());

        MvcResult asyncResult = mockMvc.perform(post("/api/ai/chat/stream")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .with(req -> { req.setRemoteAddr(visitorId); return req; })
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitorId", visitorId,
                                "conversationId", conversationId,
                                "message", "这两台对比栏手机哪个更合适",
                                "pageContext", Map.of(
                                        "path", "/compare",
                                        "deviceSlug", dev1Slug,
                                        "compareIds", List.of(dev1Id, dev2Id)
                                )
                        ))))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult finalResult = mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andReturn();

        String body = finalResult.getResponse().getContentAsString();
        assertTrue(body.contains("event:meta"), body);
        assertTrue(body.contains("event:delta"), body);
        assertTrue(body.contains("event:cards"), body);
        assertTrue(body.contains("event:actions"), body);
        assertTrue(body.contains("FAVORITE_DEVICE"), body);
        assertTrue(body.contains(dev1Name), body);
        assertTrue(body.contains("event:done"), body);

        assertNotNull(capturedPrompt.get());
        assertTrue(capturedPrompt.get().contains(dev1Name));
        assertTrue(capturedPrompt.get().contains(dev2Name));
        assertEquals(beforeHeat1, redisUtils.zScore("device:hot:all", dev1Id.toString()));
        assertEquals(beforeHeat2, redisUtils.zScore("device:hot:all", dev2Id.toString()));

        mockMvc.perform(post("/api/ai/chat/stream")
                        .header("Authorization", "Bearer " + userToken)
                        .with(req -> { req.setRemoteAddr(visitorId); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .content(chatRequest("继续").replace(visitorId, UUID.randomUUID().toString())))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(429));

        String userOwner = "u:" + user01Id;
        assertEquals(2, memoryService.loadHistory("openai", userOwner, conversationId).size());
        assertTrue(memoryService.loadHistory("ollama", userOwner, conversationId).isEmpty());

        mockMvc.perform(delete("/api/ai/conversations/{conversationId}", conversationId)
                        .header("Authorization", "Bearer " + userToken)
                        .param("visitorId", visitorId))
                .andExpect(status().isOk());
        assertTrue(memoryService.loadHistory("openai", userOwner, conversationId).isEmpty());
    }

    @Test
    void realDatabaseToolsVerifyPriceSortProcessorSearchBrandTreeAndCompactListAndDetailMatch() {
        AiSiteTools tools = new AiSiteTools(
                new AiToolContext(null, "openai"),
                deviceService, deviceMapper, brandService, knowledgeService, favoriteMapper, correctionMapper
        );

        // 1. 价格升序确实按 price_value 升序返回
        List<Map<String, Object>> cheapest = tools.searchDevices("phones", null, null, null, 4000, "priceValue", 5);
        assertTrue(cheapest.size() >= 2);
        BigDecimal prev = null;
        for (Map<String, Object> row : cheapest) {
            BigDecimal current = (BigDecimal) row.get("priceValue");
            assertNotNull(current);
            if (prev != null) {
                assertTrue(current.compareTo(prev) >= 0, "价格升序结果应单调不减");
            }
            prev = current;
        }

        // 2. 处理器关键词穿透 specs JSON 检索
        assertFalse(tools.searchDevices("phones", null, "骁龙", null, null, "released", 5).isEmpty());

        // 3. 显式断言测试库基准机型与品牌存在（禁止条件跳过导致假通过），并同时验证单机解析与列表搜索的省略空格兼容
        Long hasIphone16 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM devices WHERE deleted=0 AND name='Apple iPhone 16'", Long.class);
        Long hasIphone16Pro = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM devices WHERE deleted=0 AND name='Apple iPhone 16 Pro'", Long.class);
        Long hasRedMagic = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM brands WHERE deleted=0 AND name='红魔'", Long.class);
        assertTrue(hasIphone16 != null && hasIphone16 > 0, "测试库应包含 Apple iPhone 16 基准机型");
        assertTrue(hasIphone16Pro != null && hasIphone16Pro > 0, "测试库应包含 Apple iPhone 16 Pro 基准机型");
        assertTrue(hasRedMagic != null && hasRedMagic > 0, "测试库应包含红魔三级品牌基准数据");

        // 单设备详情匹配
        assertEquals("Apple iPhone 16", tools.getDeviceDetail("iPhone 16").get("name"));
        assertEquals("Apple iPhone 16", tools.getDeviceDetail("iPhone16").get("name"));
        assertEquals("Apple iPhone 16 Pro", tools.getDeviceDetail("iPhone16Pro").get("name"));
        assertEquals("Apple iPhone 16 Pro", tools.getDeviceDetail("iPhone 16Pro").get("name"));

        // 单机详情附加受控长度的扩展规格摘要与来源，未匹配外部规格的机型不附加该字段。
        Map<String, Object> proDetail = tools.getDeviceDetail("iPhone 16 Pro");
        assertEquals("Apple iPhone 16 Pro", proDetail.get("name"));
        Object digestValue = proDetail.get("detailSpecsDigest");
        assertInstanceOf(String.class, digestValue);
        String detailSpecsDigest = (String) digestValue;
        assertFalse(detailSpecsDigest.isBlank());
        assertTrue(detailSpecsDigest.length() <= 1500, "单机详情摘要长度应受控");
        assertTrue(detailSpecsDigest.contains("尺寸") || detailSpecsDigest.contains("重量"));
        assertTrue(detailSpecsDigest.contains("电池") || detailSpecsDigest.contains("充电"));
        assertEquals("Apple 官方规格", proDetail.get("detailSpecsSource"));
        Map<String, Object> unmatchedDetail = tools.getDeviceDetail("nothing-phone-3");
        assertEquals("Nothing Phone (3)", unmatchedDetail.get("name"));
        assertFalse(unmatchedDetail.containsKey("detailSpecsDigest"));
        assertFalse(unmatchedDetail.containsKey("detailSpecsSource"));

        // AI 设备列表搜索同样支持省略空格关键词（iPhone16 / iPhone16Pro / iPhone 16Pro）
        assertTrue(tools.searchDevices("phones", null, "iPhone16", null, null, "released", 6)
                .stream().anyMatch(r -> "Apple iPhone 16".equals(r.get("name"))));
        assertTrue(tools.searchDevices("phones", null, "iPhone16Pro", null, null, "released", 6)
                .stream().anyMatch(r -> "Apple iPhone 16 Pro".equals(r.get("name"))));
        assertTrue(tools.searchDevices("phones", null, "iPhone 16Pro", null, null, "released", 6)
                .stream().anyMatch(r -> "Apple iPhone 16 Pro".equals(r.get("name"))));

        // 4. 三级品牌树查询（红魔 -> 努比亚 -> 中兴）
        Map<String, Object> info = tools.getBrandInfo("红魔");
        assertEquals(true, info.get("found"));
        assertEquals("努比亚", info.get("parentBrand"));
        assertEquals("中兴", info.get("rootBrand"));
    }

    @Test
    void concurrentTurnsSurviveAndClearedConversationRejectsLateWrites() throws Exception {
        String owner = "u:" + user01Id;
        String generation = memoryService.beginTurn("openai", owner, conversationId);
        assertNotNull(generation);
        assertEquals(generation, memoryService.beginTurn("openai", owner, conversationId));
        CompletableFuture.allOf(
                CompletableFuture.runAsync(() -> memoryService.appendTurn("openai", owner, conversationId, generation, "q1", "a1")),
                CompletableFuture.runAsync(() -> memoryService.appendTurn("openai", owner, conversationId, generation, "q2", "a2"))
        ).join();
        assertEquals(4, memoryService.loadHistory("openai", owner, conversationId).size());
        mockMvc.perform(delete("/api/ai/conversations/{id}", conversationId)
                        .header("Authorization", "Bearer " + userToken)
                        .with(req -> { req.setRemoteAddr(visitorId); return req; }))
                .andExpect(status().isOk());
        assertTrue(memoryService.loadHistory("openai", owner, conversationId).isEmpty());
        assertFalse(memoryService.isTurnActive("openai", owner, conversationId, generation));
        String next = memoryService.beginTurn("openai", owner, conversationId);
        assertNotEquals(generation, next);
        memoryService.appendTurn("openai", owner, conversationId, next, "新问题", "新回答");
        memoryService.appendTurn("openai", owner, conversationId, generation, "旧问题", "迟到的回复");
        var history = memoryService.loadHistory("openai", owner, conversationId);
        assertEquals(2, history.size());
        assertEquals("新问题", history.get(0).getContent());
    }

    @Test
    void committedArticleChangesRefreshSearchWithoutManualRebuild() throws Exception {
        String marker = UUID.randomUUID().toString().replace("-", "");
        String title = "测试文章" + marker;
        String content = objectMapper.writeValueAsString(Map.of("title", title, "category", "news",
                "content", marker, "status", 1));
        // 独立实例没有收到本节点回调，只能依赖已提交的共享版本感知变更。
        var remote = new AiKnowledgeServiceImpl(articleMapper, Optional.of(knowledgeDocs), aiProperties,
                Optional.empty(), Optional.empty());
        assertTrue(remote.search(marker, 3).isEmpty());
        assertTrue(knowledgeService.search(marker, 3).isEmpty());
        try {
            mockMvc.perform(post("/api/admin/articles").header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON).content(content))
                    .andExpect(status().isOk());
            Long id = jdbcTemplate.queryForObject("SELECT id FROM articles WHERE title=?", Long.class, title);
            assertFalse(knowledgeService.search(marker, 3).isEmpty());
            assertFalse(remote.search(marker, 3).isEmpty());
            long initial = knowledgeDocs.currentRevision();
            transactionTemplate.executeWithoutResult(tx -> {
                articleService.batchUpdateArticleStatus(List.of(id), 0);
                tx.setRollbackOnly();
            });
            assertEquals(initial, knowledgeDocs.currentRevision());
            var beforeRemoval = remote.prepareRebuild("openai");
            articleService.batchUpdateArticleStatus(List.of(id), 0);
            assertFalse(beforeRemoval.publish());
            assertTrue(remote.search(marker, 3).isEmpty());
            assertTrue(knowledgeService.search(marker, 3).isEmpty());
            articleService.batchUpdateArticleStatus(List.of(id), 1);
            assertFalse(knowledgeService.search(marker, 3).isEmpty());
            articleService.deleteArticle(id);
            assertTrue(knowledgeService.search(marker, 3).isEmpty());
        } finally {
            jdbcTemplate.update("DELETE FROM articles WHERE title=?", title);
            knowledgeService.invalidateIndex();
        }
    }

    @Test
    @Transactional
    void adminCanUpdatePersistedAiConfigWithMaskingAuditAndCleanRestore() throws Exception {
        // MockMvc 同步请求加入测试事务，失败时也由 Spring 回滚，不删除共享配置或其他请求的日志。
        String testModel = "ai-it-" + UUID.randomUUID();
        String originalModel = aiProperties.getOpenai().getModel();
        long version = aiProviderService.getAdminConfig().getConfigVersion();
        String validBody = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("configVersion", version),
                Map.entry("openaiBaseUrl", "https://api.example.com"),
                Map.entry("openaiApiKey", "sk-it-secret-token-7788"),
                Map.entry("clearOpenaiApiKey", false),
                Map.entry("openaiModel", testModel),
                Map.entry("openaiEmbeddingModel", ""),
                Map.entry("ollamaBaseUrl", "http://127.0.0.1:11434"),
                Map.entry("ollamaModel", "qwen2.5:14b"),
                Map.entry("ollamaEmbeddingModel", ""),
                Map.entry("rateLimitPerMinute", 36),
                Map.entry("memoryMaxMessages", 18),
                Map.entry("memoryTtlMinutes", 240)
        ));

        // 1. 普通用户禁止更新配置或发起连通性测试
        mockMvc.perform(put("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/ai/test")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"openai\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/ai/models")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"openai\"}"))
                .andExpect(status().isForbidden());

        // 2. 非法参数（限流越界、非法模型提供方）触发 @Valid 400
        mockMvc.perform(put("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"openaiBaseUrl\":\"https://api.example.com\",\"openaiModel\":\"m\",\"ollamaBaseUrl\":\"http://127.0.0.1:11434\",\"ollamaModel\":\"q\",\"rateLimitPerMinute\":0,\"memoryMaxMessages\":12,\"memoryTtlMinutes\":60}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/ai/models")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"invalid\"}"))
                .andExpect(status().isBadRequest());

        // 2.5 管理员通过 /api/admin/ai/models 拉取云端模型清单并分类返回
        HttpServer mockCloud = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockCloud.createContext("/v1/models", exchange -> {
            byte[] body = "{\"data\":[{\"id\":\"deepseek-chat\"},{\"id\":\"deepseek-reasoner\"},{\"id\":\"text-embedding-3-small\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockCloud.start();
        try {
            String mockCloudUrl = "http://127.0.0.1:" + mockCloud.getAddress().getPort();
            mockMvc.perform(post("/api/admin/ai/models")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "provider", "openai",
                                    "baseUrl", mockCloudUrl,
                                    "apiKey", "sk-it-fetch-only-key"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.provider").value("openai"))
                    .andExpect(jsonPath("$.data.chatModels[0]").value("deepseek-chat"))
                    .andExpect(jsonPath("$.data.chatModels[1]").value("deepseek-reasoner"))
                    .andExpect(jsonPath("$.data.embeddingModels[0]").value("text-embedding-3-small"));
        } finally {
            mockCloud.stop(0);
        }

        // 3. 管理员保存配置成功，返回脱敏密钥且落库为密文
        MvcResult updated = mockMvc.perform(put("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.openaiConfigured").value(true))
                .andExpect(jsonPath("$.data.openaiApiKeyMasked").value("sk-****7788"))
                .andExpect(jsonPath("$.data.openaiModel").value(testModel))
                .andExpect(jsonPath("$.data.ollamaModel").value("qwen2.5:14b"))
                .andExpect(jsonPath("$.data.rateLimitPerMinute").value(36))
                .andExpect(jsonPath("$.data.memoryMaxMessages").value(18))
                .andExpect(jsonPath("$.data.memoryTtlMinutes").value(240))
                .andReturn();
        assertFalse(updated.getResponse().getContentAsString().contains("sk-it-secret-token-7788"),
                "响应中绝不允许出现 API Key 明文");

        String encInDb = jdbcTemplate.queryForObject(
                "SELECT openai_api_key_enc FROM ai_runtime_config WHERE id = 1", String.class);
        assertNotNull(encInDb);
        assertTrue(encInDb.startsWith("enc:v1:"));
        assertFalse(encInDb.contains("sk-it-secret-token-7788"));

        String auditReason = jdbcTemplate.queryForObject(
                "SELECT reason FROM admin_action_logs WHERE target_type='AI_CONFIG' AND action='UPDATE_CONFIG' AND reason LIKE ?",
                String.class, "%" + testModel + "%");
        assertNotNull(auditReason);
        assertTrue(auditReason.contains("apiKey=updated"));
        assertFalse(auditReason.contains("sk-it-secret-token-7788"));

        // 陈旧请求即使仅改限流，也不得覆盖已保存的模型或追加成功日志。
        mockMvc.perform(put("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(validBody))
                .andExpect(status().isConflict());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_action_logs WHERE target_type='AI_CONFIG' AND reason LIKE ?",
                Integer.class, "%" + testModel + "%"));
        assertEquals(version + 1, objectMapper.readTree(updated.getResponse().getContentAsByteArray())
                .path("data").path("configVersion").asLong());
        validBody = validBody.replace("\"configVersion\":" + version, "\"configVersion\":" + (version + 1));
        // 未提交时以事务内的配置行为准，换地址不能沿用刚写入的密钥。
        mockMvc.perform(put("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody.replace("https://api.example.com", "https://other.example.com")
                                .replace("sk-it-secret-token-7788", "")))
                .andExpect(status().isBadRequest());

        // 清空只改变事务中的密文，连通性与提交后生效逻辑由本地模拟服务单测覆盖。
        String clearBody = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("configVersion", version + 1),
                Map.entry("openaiBaseUrl", "https://api.example.com"),
                Map.entry("openaiApiKey", ""),
                Map.entry("clearOpenaiApiKey", true),
                Map.entry("openaiModel", testModel),
                Map.entry("openaiEmbeddingModel", ""),
                Map.entry("ollamaBaseUrl", "http://127.0.0.1:11434"),
                Map.entry("ollamaModel", "qwen2.5:14b"),
                Map.entry("ollamaEmbeddingModel", ""),
                Map.entry("rateLimitPerMinute", 36),
                Map.entry("memoryMaxMessages", 18),
                Map.entry("memoryTtlMinutes", 240)
        ));
        mockMvc.perform(put("/api/admin/ai/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(clearBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.openaiConfigured").value(false))
                .andExpect(jsonPath("$.data.openaiApiKeyMasked").value(""));
        assertEquals("", jdbcTemplate.queryForObject(
                "SELECT openai_api_key_enc FROM ai_runtime_config WHERE id = 1", String.class));
        assertEquals(originalModel, aiProperties.getOpenai().getModel());

        TestTransaction.flagForRollback();
        TestTransaction.end();
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_runtime_config WHERE openai_model = ?", Integer.class, testModel));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_action_logs WHERE target_type='AI_CONFIG' AND reason LIKE ?",
                Integer.class, "%" + testModel + "%"));
        assertEquals(originalModel, aiProviderService.getAdminConfig().getOpenaiModel());
    }

    private String chatRequest(String message) {
        return objectMapper.writeValueAsString(Map.of(
                "conversationId", conversationId, "visitorId", visitorId, "message", message));
    }

}
