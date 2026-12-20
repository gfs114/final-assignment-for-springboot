package com.example.backend.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * JWT 签发与校验工具，基于 HMAC-SHA256 对称签名，支持普通会话（默认 24 小时）与记住登录（默认 7 天）两档有效期。
 */
@Slf4j
@Component
public class JwtUtils {

    @Value("${jwt.secret:mySecretKeyForJWTTokenGenerationAndValidation2024}")
    private String secret;

    @Value("${jwt.expiration:86400000}")
    private Long expiration;

    @Value("${jwt.remember-expiration:604800000}")
    private Long rememberExpiration;

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public Date extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration);
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    public Claims extractAllClaims(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(getSignKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (Exception e) {
            log.error("解析 JWT 失败: {}", e.getMessage());
            throw new RuntimeException("JWT 解析失败");
        }
    }

    private Boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    public String generateToken(UserDetails userDetails) {
        return generateToken(userDetails, false);
    }

    /**
     * 按登录模式签发 JWT，勾选记住登录时使用 7 天有效期，否则使用 24 小时默认有效期。
     */
    public String generateToken(UserDetails userDetails, boolean rememberMe) {
        log.info("开始生成 Token，用户: {}, 记住登录: {}", userDetails.getUsername(), rememberMe);

        Map<String, Object> claims = new HashMap<>();
        String authorities = userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.joining(","));
        claims.put("authorities", authorities);

        return createToken(claims, userDetails.getUsername(), getExpirationMs(rememberMe));
    }

    public long getExpirationMs(boolean rememberMe) {
        long base = expiration != null ? expiration : 86400000L;
        if (!rememberMe) {
            return base;
        }
        return rememberExpiration != null ? rememberExpiration : 604800000L;
    }

    private String createToken(Map<String, Object> claims, String subject, long ttlMillis) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + ttlMillis);

        log.info("创建 Token - 主题: {}, 签发时间: {}, 过期时间: {}", subject, now, expiryDate);

        try {
            String token = Jwts.builder()
                    .claims(claims)
                    .id(UUID.randomUUID().toString())
                    .subject(subject)
                    .issuedAt(now)
                    .expiration(expiryDate)
                    .signWith(getSignKey())
                    .compact();

            log.info("Token 生成成功，长度: {}", token.length());
            return token;
        } catch (Exception e) {
            log.error("Token 生成失败: {}", e.getMessage(), e);
            throw new RuntimeException("JWT 生成失败", e);
        }
    }

    public Boolean validateToken(String token, UserDetails userDetails) {
        try {
            final String username = extractUsername(token);
            boolean isValid = (username.equals(userDetails.getUsername()) && !isTokenExpired(token));
            log.info("Token 验证结果: {}, 用户: {}", isValid, username);
            return isValid;
        } catch (Exception e) {
            log.error("Token 验证失败: {}", e.getMessage());
            return false;
        }
    }

    private SecretKey getSignKey() {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            byte[] newKey = new byte[32];
            System.arraycopy(keyBytes, 0, newKey, 0, Math.min(keyBytes.length, 32));
            keyBytes = newKey;
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

}
