package com.example.backend;

import com.example.backend.exception.BusinessException;
import com.example.backend.service.UserService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 两个已经通过鉴权的操作人同时修改对方，等待锁的一方必须重新核验管理资格。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminConcurrencyIntegrationTest {

    @Autowired private UserService users;
    @Autowired private JdbcTemplate db;

    @ParameterizedTest
    @CsvSource({"true,true", "false,false", "true,false"})
    void concurrentChangesLeaveOneOfTheTwoAdminsEnabled(boolean disableLeft, boolean disableRight) throws Exception {
        String prefix = "admin-it-" + UUID.randomUUID();
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CyclicBarrier(2);
        try {
            long first = createAdmin(prefix + "a");
            long second = createAdmin(prefix + "b");
            var left = pool.submit(() -> change(ready, prefix + "a", second, disableLeft));
            var right = pool.submit(() -> change(ready, prefix + "b", first, disableRight));
            var results = List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS));
            assertEquals(List.of(200, 403), results.stream().sorted().toList());
            assertEquals(1, db.queryForObject("""
                    SELECT COUNT(*) FROM users u JOIN user_roles ur ON u.id=ur.user_id
                    JOIN roles r ON r.id=ur.role_id WHERE r.role_code='ROLE_ADMIN'
                    AND u.status=1 AND u.id IN (?,?)
                    """, Integer.class, first, second));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
            db.update("DELETE ur FROM user_roles ur JOIN users u ON u.id=ur.user_id WHERE u.username IN (?,?)",
                    prefix + "a", prefix + "b");
            db.update("DELETE FROM users WHERE username IN (?,?)", prefix + "a", prefix + "b");
        }
    }

    private long createAdmin(String name) {
        db.update("INSERT INTO users(username,nickname,password) VALUES (?,?,'test-only')", name, name);
        long id = db.queryForObject("SELECT id FROM users WHERE username=?", Long.class, name);
        db.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE role_code='ROLE_ADMIN'", id);
        return id;
    }

    private int change(CyclicBarrier ready, String name, long target, boolean disable) throws Exception {
        try {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    name, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
            ready.await(5, TimeUnit.SECONDS);
            if (disable) users.updateUserStatus(target, 0);
            else users.updateUserRole(target, "USER");
            return 200;
        } catch (BusinessException error) {
            return error.getErrorCode();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
