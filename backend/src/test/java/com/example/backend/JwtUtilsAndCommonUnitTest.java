package com.example.backend;

import com.example.backend.common.JsonResult;
import com.example.backend.common.ResultCode;
import com.example.backend.common.SlugValidator;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.config.JwtUtils;
import com.example.backend.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtUtilsAndCommonUnitTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void invalidSigningKeyFailsAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> new JwtUtils(" ".repeat(32), 60000L, 120000L));
        assertThrows(IllegalArgumentException.class, () -> new JwtUtils("a".repeat(31), 60000L, 120000L));
    }

    @Test
    void jwtGenerateValidateTamperAndExpire() {
        String key = UUID.randomUUID().toString();
        JwtUtils jwtUtils = new JwtUtils(key, 60000L, 120000L);
        assertEquals(60000L, jwtUtils.getExpirationMs(false));
        assertEquals(120000L, jwtUtils.getExpirationMs(true));

        UserDetails admin = User.builder()
                .username("admin")
                .password("ignored")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .build();

        String token = jwtUtils.generateToken(admin);
        assertEquals("admin", jwtUtils.extractUsername(token));
        assertTrue(jwtUtils.validateToken(token, admin));

        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("a") ? "bb" : "aa");
        assertFalse(jwtUtils.validateToken(tampered, admin));

        UserDetails other = User.builder()
                .username("user01")
                .password("ignored")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")))
                .build();
        assertFalse(jwtUtils.validateToken(token, other));

        JwtUtils expiredJwtUtils = new JwtUtils(key, -1000L, 120000L);
        String expiredToken = expiredJwtUtils.generateToken(admin);
        assertFalse(jwtUtils.validateToken(expiredToken, admin));
    }

    @Test
    void jsonResultSerializationWithJackson3() {
        JsonResult<String> success = JsonResult.success("ok", "payload");
        JsonNode node = objectMapper.readTree(objectMapper.writeValueAsString(success));
        assertEquals(200, node.get("code").asInt());
        assertEquals("ok", node.get("message").asString());
        assertEquals("payload", node.get("data").asString());

        JsonResult<Void> failed = JsonResult.failed(ResultCode.FORBIDDEN);
        JsonNode failNode = objectMapper.readTree(objectMapper.writeValueAsString(failed));
        assertEquals(403, failNode.get("code").asInt());
    }

    @Test
    void storageUrlNormalizerAndSlugValidator() {
        assertNull(StorageUrlNormalizer.normalize(null));
        assertEquals("", StorageUrlNormalizer.normalize("   "));
        assertEquals("/images/phones/apple-iphone-16.jpg", StorageUrlNormalizer.normalize("images/phones/apple-iphone-16.jpg"));
        assertEquals("/uploads/2026/12/06/a.png", StorageUrlNormalizer.normalize("/uploads/2026/12/06/a.png"));
        assertEquals("https://cdn.example.com/a.jpg", StorageUrlNormalizer.normalize("https://cdn.example.com/a.jpg"));

        assertDoesNotThrow(() -> SlugValidator.validateSlug("apple-iphone-16-pro"));
        assertThrows(BusinessException.class, () -> SlugValidator.validateSlug("Invalid_Slug"));
        assertThrows(BusinessException.class, () -> SlugValidator.validateSlug("hot"));
        assertThrows(BusinessException.class, () -> SlugValidator.validateSlug("compare"));
        assertThrows(BusinessException.class, () -> SlugValidator.validateSlug("page"));
        assertThrows(BusinessException.class, () -> SlugValidator.validateSlug("stats"));
        assertThrows(BusinessException.class, () -> SlugValidator.validateSlug("id"));

        assertDoesNotThrow(() -> SlugValidator.validateCategory("phones"));
        assertThrows(BusinessException.class, () -> SlugValidator.validateCategory("cameras"));
    }

}
