package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.backend.config.JwtUtils;
import com.example.backend.dto.LoginDTO;
import com.example.backend.dto.RegisterDTO;
import com.example.backend.entity.SysRole;
import com.example.backend.entity.SysUserRole;
import com.example.backend.entity.User;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.SysRoleMapper;
import com.example.backend.mapper.SysUserRoleMapper;
import com.example.backend.mapper.UserMapper;
import com.example.backend.mapper.UserTokenMapper;
import com.example.backend.service.AuthService;
import com.example.backend.vo.LoginVO;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 认证业务实现，负责用户注册、Spring Security 密码校验及按记住登录选项签发对应时长的 JWT。
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserMapper userMapper;
    private final UserTokenMapper userTokenMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtils jwtUtils;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> register(RegisterDTO dto) {
        String username = dto.getUsername().trim();
        // 逻辑删除的账号仍占用用户名唯一索引，注册查重需要包含历史记录。
        if (userMapper.countAllByUsername(username) > 0) {
            throw new BusinessException(400, "用户名已存在，请更换其他用户名");
        }
        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setNickname(dto.getNickname().trim());
        user.setEmail(dto.getEmail() != null && !dto.getEmail().isBlank() ? dto.getEmail().trim() : null);
        user.setStatus(1);
        user.setDeleted(0);
        userMapper.insert(user);

        // 注册与绑定默认角色共用事务，基础角色缺失时一并撤销新账号。
        SysRole userRole = sysRoleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleCode, "ROLE_USER"));
        if (userRole == null) {
            throw new BusinessException(500, "系统基础角色 ROLE_USER 未初始化");
        }
        SysUserRole mapping = new SysUserRole();
        mapping.setUserId(user.getId());
        mapping.setRoleId(userRole.getId());
        sysUserRoleMapper.insert(mapping);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", user.getId());
        data.put("username", user.getUsername());
        data.put("nickname", user.getNickname());
        data.put("role", "USER");
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO login(LoginDTO dto) {
        // 与改密串行化，防止旧密码验证成功后，令牌在改密事务结束后才登记。
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, dto.getUsername().trim()).last("FOR UPDATE"));
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(dto.getUsername().trim(), dto.getPassword())
            );
        } catch (DisabledException ex) {
            throw new BusinessException(401, "账号已被禁用");
        } catch (BadCredentialsException ex) {
            throw new BusinessException(401, "用户名或密码错误");
        } catch (AuthenticationException ex) {
            throw new BusinessException(401, "用户名或密码错误");
        }

        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        if (user == null) {
            throw new BusinessException(401, "用户名或密码错误");
        }

        List<String> authorities = userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        // 前端导航使用单一主角色，优先级严格保持 ADMIN > REVIEWER > USER。
        String role = authorities.contains("ROLE_ADMIN")
                ? "ADMIN"
                : (authorities.contains("ROLE_REVIEWER") ? "REVIEWER" : "USER");
        boolean rememberMe = Boolean.TRUE.equals(dto.getRememberMe());
        long expiresIn = jwtUtils.getExpirationMs(rememberMe);
        String token = jwtUtils.generateToken(userDetails, rememberMe);
        Claims claims = jwtUtils.extractAllClaims(token);
        // 按签发的令牌编号和到期时间登记会话，允许单独撤销某次登录。
        userTokenMapper.removeExpired(System.currentTimeMillis());
        userTokenMapper.register(user.getId(), claims.getId(), claims.getExpiration().getTime());

        return new LoginVO(
                token,
                user.getId(),
                user.getUsername(),
                user.getNickname(),
                role,
                authorities,
                expiresIn
        );
    }

    @Override
    public boolean usernameExists(String username) {
        if (username == null) {
            return false;
        }
        String trimmed = username.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        return userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, trimmed)) > 0;
    }

}
