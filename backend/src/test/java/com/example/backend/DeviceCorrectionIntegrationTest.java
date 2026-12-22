package com.example.backend;

import com.example.backend.util.RedisUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 使用独立设备验证真实提交、并发与回滚，清理范围限定为本用例设备。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceCorrectionIntegrationTest extends SessionIntegrationSupport {
    private static final String USER = "/api/user/corrections";
    private static final String ADMIN = "/api/admin/corrections";
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private RedisUtils redis;
    @Autowired private PlatformTransactionManager transactions;
    private final ObjectMapper json = new ObjectMapper();
    private final String slug = "correction-" + UUID.randomUUID();
    private long deviceId;
    private String user;
    private String admin;

    @BeforeEach
    void createDevice() throws Exception {
        user = login("user01", "user123456");
        admin = login("admin", "admin123");
        db.update("""
                INSERT INTO devices(slug,category,brand,root_brand,name,summary,price_value,specs)
                VALUES (?,'phones','Apple','Apple',?,'原简介',99,
                        JSON_OBJECT('屏幕','小屏','内存/存储','8GB','扩展参数','保留'))
                """, slug, slug);
        deviceId = db.queryForObject("SELECT id FROM devices WHERE slug=?", Long.class, slug);
    }

    @AfterEach
    void cleanup() {
        if (deviceId == 0) return;
        db.update("DELETE a FROM admin_action_logs a JOIN device_corrections c ON a.target_id=c.id "
                + "WHERE a.target_type='DEVICE_CORRECTION' AND c.device_id=?", deviceId);
        db.update("DELETE FROM device_corrections WHERE device_id=?", deviceId);
        db.update("DELETE FROM device_skus WHERE device_id=?", deviceId);
        db.update("DELETE FROM devices WHERE id=? AND slug=?", deviceId, slug);
        redis.delete("device:id:" + deviceId);
        redis.delete("device:slug:" + slug);
    }

    @Test
    void restrictsFieldsAndOwnerAndAllowsResubmissionAfterWithdrawal() throws Exception {
        db.update("INSERT INTO device_skus(device_id,label) VALUES (?,'8GB')", deviceId);
        mvc.perform(get(USER)).andExpect(status().isUnauthorized());
        request(get(ADMIN), user, 403);
        request(get(ADMIN + "/logs"), user, 403);
        JsonNode fields = request(get(USER + "/fields/" + deviceId), user, 200);
        assertEquals(2, fields.size());
        assertEquals("小屏", fields.path("specs.屏幕").asString());
        for (String key : new String[]{"price", "price_value", "released", "brand", "category", "slug",
                "specs.扩展参数", "specs.未知", "specs.内存/存储"}) {
            request(submit(key, "8GB", "16GB"), user, 400);
        }
        request(submit("summary", "原简介", " "), user, 400);
        request(submit("summary", "过时", "建议"), user, 409);
        request(submit("summary", "原简介", "原简介"), user, 400);
        long id = ticket();
        request(submit("summary", "原简介", "重复"), user, 409);
        request(put(USER + "/" + id + "/withdraw"), admin, 409);
        request(review(id, true, ""), user, 403);
        request(put(USER + "/" + id + "/withdraw"), user, 200);
        request(review(id, true, ""), admin, 409);
        assertEquals("WITHDRAWN", state(id));
        assertNotEquals(id, ticket());
    }

    @Test
    void approvalChangesOnlyTheRequestedKeyAndEvictsCaches() throws Exception {
        long id = request(submit("specs.屏幕", "小屏", "大屏"), user, 200).asLong();
        db.update("UPDATE devices SET summary='另改简介' WHERE id=?", deviceId);
        redis.set("device:id:" + deviceId, "old", 60, TimeUnit.SECONDS);
        redis.set("device:slug:" + slug, "old", 60, TimeUnit.SECONDS);
        request(review(id, true, "核对通过"), admin, 200);
        request(review(id, true, ""), admin, 409);
        assertNull(redis.get("device:id:" + deviceId));
        assertNull(redis.get("device:slug:" + slug));
        assertEquals(1, db.queryForObject("""
                SELECT COUNT(*) FROM devices WHERE id=? AND price_value=99 AND summary='另改简介'
                AND specs->>'$."屏幕"'='大屏' AND specs->>'$."扩展参数"'='保留'
                """, Integer.class, deviceId));
        JsonNode log = request(get(ADMIN + "/logs"), admin, 200).path("records").get(0);
        assertEquals(id, log.path("id").asLong());
        assertEquals("大屏", log.path("newValue").asString());
        assertTrue(log.path("operatorId").asLong() > 0);
        assertEquals("APPROVED", state(id));
    }

    @Test
    void conflictsCanBeRejectedAndOnlySubmitterSeesFeedback() throws Exception {
        long id = ticket();
        db.update("UPDATE devices SET summary='后台已更新' WHERE id=?", deviceId);
        request(review(id, true, ""), admin, 409);
        assertEquals("PENDING", state(id));
        request(review(id, false, " "), admin, 400);
        request(review(id, false, "资料已更新"), admin, 200);
        JsonNode row = request(get(USER).param("status", "REJECTED"), user, 200).path("records").get(0);
        assertEquals("资料已更新", row.path("reason").asString());
        assertTrue(row.path("operatorId").isNull() || row.path("operatorId").isMissingNode());
        assertFalse(request(get(USER), admin, 200).toString().contains(slug));
        assertEquals("后台已更新", summary());
    }

    @Test
    void rejectsNewSkuDependencyAndDeletedDevice() throws Exception {
        long memory = request(submit("specs.内存/存储", "8GB", "16GB"), user, 200).asLong();
        db.update("INSERT INTO device_skus(device_id,label) VALUES (?,'8GB')", deviceId);
        request(review(memory, true, ""), admin, 409);
        long id = ticket();
        db.update("UPDATE devices SET deleted=1 WHERE id=?", deviceId);
        request(review(id, true, ""), admin, 409);
        request(review(id, false, "已下架"), admin, 200);
        assertEquals("REJECTED", state(id));
    }

    @Test
    void rollbackPreservesTicketDeviceAndCache() throws Exception {
        long id = ticket();
        redis.set("device:id:" + deviceId, "old", 60, TimeUnit.SECONDS);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertDoesNotThrow(() -> request(review(id, true, ""), admin, 200));
            assertEquals("新简介", summary());
            tx.setRollbackOnly();
        });
        assertEquals("原简介", summary());
        assertEquals("PENDING", state(id));
        assertEquals(0, logs(id));
        assertEquals("old", redis.get("device:id:" + deviceId));
    }

    @Test
    void concurrentReviewsCommitOnlyOnce() throws Exception {
        long id = ticket();
        raceApproval(id, review(id, true, ""), admin);
        assertEquals(1, logs(id));
        assertEquals("新简介", summary());
    }

    @Test
    void withdrawalAndApprovalHaveOneConsistentOutcome() throws Exception {
        long id = ticket();
        int approval = raceApproval(id, put(USER + "/" + id + "/withdraw"), user);
        boolean approved = approval == 200;
        assertEquals(approved ? "APPROVED" : "WITHDRAWN", state(id));
        assertEquals(approved ? "新简介" : "原简介", summary());
        assertEquals(approved ? 1 : 0, logs(id));
    }

    // 两个线程均准备就绪后同时放行，断言只有一方可以改变工单状态。
    private int raceApproval(long id, MockHttpServletRequestBuilder other, String bearer) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var first = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(review(id, true, "").header("Authorization", admin))
                        .andReturn().getResponse().getStatus();
            });
            var second = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(other.header("Authorization", bearer)).andReturn().getResponse().getStatus();
            });
            int approval = first.get(10, TimeUnit.SECONDS);
            int competitor = second.get(10, TimeUnit.SECONDS);
            assertEquals(200, Math.min(approval, competitor));
            assertEquals(409, Math.max(approval, competitor));
            return approval;
        } finally {
            pool.shutdownNow();
        }
    }

    private String login(String username, String password) throws Exception {
        var body = json.writeValueAsString(Map.of("username", username, "password", password, "rememberMe", false));
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + trackToken(json.readTree(result.getResponse().getContentAsByteArray())
                .path("data").path("token").asString());
    }

    private MockHttpServletRequestBuilder submit(String key, String oldValue, String newValue) {
        return post(USER).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "deviceId", deviceId, "fieldKey", key, "oldValue", oldValue, "newValue", newValue, "evidence", "产品手册")));
    }

    private MockHttpServletRequestBuilder review(long id, boolean approved, String reason) {
        return put(ADMIN + "/" + id + "/review").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("approved", approved, "reason", reason)));
    }

    private JsonNode request(MockHttpServletRequestBuilder request, String bearer, int code) throws Exception {
        var result = mvc.perform(request.header("Authorization", bearer)).andExpect(status().is(code)).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray()).path("data");
    }

    private long ticket() throws Exception {
        return request(submit("summary", "原简介", "新简介"), user, 200).asLong();
    }

    private String summary() {
        return db.queryForObject("SELECT summary FROM devices WHERE id=?", String.class, deviceId);
    }

    private String state(long id) {
        return db.queryForObject("SELECT status FROM device_corrections WHERE id=?", String.class, id);
    }

    private int logs(long id) {
        return db.queryForObject("SELECT COUNT(*) FROM admin_action_logs WHERE target_type='DEVICE_CORRECTION' AND target_id=?",
                Integer.class, id);
    }
}
