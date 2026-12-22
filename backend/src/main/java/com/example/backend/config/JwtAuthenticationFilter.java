package com.example.backend.config;

import com.example.backend.mapper.UserTokenMapper;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * JWT 认证过滤器：从请求头提取 Bearer Token，校验签名与账号启用状态后写入 SecurityContext。
 * 令牌无效时继续过滤链，公开接口仍可匿名访问，受保护接口由 Spring Security 返回 401。
 */
@Slf4j
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtils jwtUtils;
    private final UserTokenMapper userTokenMapper;
    private final UserDetailsService userDetailsService;

    // 使用 @Lazy 打破 SecurityConfig -> JwtAuthenticationFilter -> UserDetailsService 的循环依赖
    public JwtAuthenticationFilter(JwtUtils jwtUtils, UserTokenMapper userTokenMapper, @Lazy UserDetailsService userDetailsService) {
        this.jwtUtils = jwtUtils;
        this.userTokenMapper = userTokenMapper;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }
        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }
        try {
            // 一次解析同时验证签名和过期时间，旧版无编号或已撤销的令牌不可继续使用。
            Claims claims = jwtUtils.extractAllClaims(token);
            String username = claims.getSubject();
            String tokenId = claims.getId();
            if (username != null && tokenId != null && SecurityContextHolder.getContext().getAuthentication() == null
                    && userTokenMapper.isActive(tokenId, username, System.currentTimeMillis())) {
                UserDetails userDetails = userDetailsService.loadUserByUsername(username);
                if (userDetails.isEnabled() && username.equals(userDetails.getUsername())) {
                    // 退出登录只撤销当前令牌，编号取自已验证的请求。
                    request.setAttribute("jwtTokenId", tokenId);
                    UsernamePasswordAuthenticationToken authToken =
                            new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authToken);
                }
            }
        } catch (Exception ex) {
            log.warn("JWT 校验失败: {}", ex.getMessage());
        }
        filterChain.doFilter(request, response);
    }

}
