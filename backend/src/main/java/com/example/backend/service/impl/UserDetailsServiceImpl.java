package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.backend.entity.User;
import com.example.backend.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

/** 登录和令牌认证共用数据库中的角色与启用状态，管理员调整权限后，下次请求即可生效。 */
@Service
@RequiredArgsConstructor
public class UserDetailsServiceImpl implements UserDetailsService {

    private final UserMapper userMapper;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username));
        if (user == null) {
            throw new UsernameNotFoundException("用户不存在: " + username);
        }
        // 缺少角色关联时只授予普通用户权限，账号状态为空时仍按禁用处理。
        List<String> roleCodes = userMapper.findRoleCodesByUserId(user.getId());
        List<SimpleGrantedAuthority> authorities = (roleCodes == null || roleCodes.isEmpty())
                ? List.of(new SimpleGrantedAuthority("ROLE_USER"))
                : roleCodes.stream().map(SimpleGrantedAuthority::new).toList();
        boolean disabled = user.getStatus() == null || user.getStatus() == 0;
        return org.springframework.security.core.userdetails.User.builder()
                .username(user.getUsername())
                .password(user.getPassword())
                .authorities(authorities)
                .disabled(disabled)
                .build();
    }

}
