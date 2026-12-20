package com.example.backend;

import com.example.backend.config.JwtUtils;
import com.example.backend.mapper.UserTokenMapper;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

/** 需要实际提交事务的缓存测试只回收本用例签发的令牌，不影响同账号其他会话。 */
abstract class SessionIntegrationSupport {

    @Autowired
    private UserTokenMapper tokenMapper;

    @Autowired
    private JwtUtils jwt;

    private final List<String> tokenIds = new ArrayList<>();

    protected String trackToken(String token) {
        tokenIds.add(jwt.extractAllClaims(token).getId());
        return token;
    }

    @AfterEach
    void removeTestSessions() {
        tokenIds.forEach(tokenMapper::revoke);
    }
}
