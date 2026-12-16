package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.dto.PasswordUpdateDTO;
import com.example.backend.dto.UpdateProfileDTO;
import com.example.backend.entity.SysRole;
import com.example.backend.entity.SysUserRole;
import com.example.backend.entity.User;
import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.SysRoleMapper;
import com.example.backend.mapper.SysUserRoleMapper;
import com.example.backend.mapper.UserMapper;
import com.example.backend.service.UserService;
import com.example.backend.vo.UserProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户管理业务实现，负责当前登录用户上下文解析、个人资料/密码修改以及后台角色与启停控制。
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    private final SysRoleMapper sysRoleMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            throw new BusinessException(401, "未登录或 Token 已过期");
        }
        String username = authentication.getName();
        User user = getOne(new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (user == null) {
            throw new BusinessException(401, "当前登录用户不存在");
        }
        return user;
    }

    @Override
    public UserProfileVO getProfile() {
        User user = getCurrentUser();
        return toProfileVO(user);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserProfileVO updateProfile(UpdateProfileDTO dto) {
        User current = getCurrentUser();
        String trimmedNickname = dto.getNickname().trim();
        String normalizedEmail = (dto.getEmail() == null || dto.getEmail().isBlank())
                ? null
                : dto.getEmail().trim();
        update(
                new User(),
                new LambdaUpdateWrapper<User>()
                        .eq(User::getId, current.getId())
                        .set(User::getNickname, trimmedNickname)
                        .set(User::getEmail, normalizedEmail)
        );
        return toProfileVO(getById(current.getId()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePassword(PasswordUpdateDTO dto) {
        User user = getCurrentUser();
        if (!dto.getNewPassword().equals(dto.getConfirmPassword())) {
            throw new BusinessException(400, "两次输入的新密码不一致");
        }
        if (dto.getOldPassword().equals(dto.getNewPassword())) {
            throw new BusinessException(400, "新密码不能与旧密码相同");
        }
        if (!passwordEncoder.matches(dto.getOldPassword(), user.getPassword())) {
            throw new BusinessException(400, "旧密码不正确");
        }
        User update = new User();
        update.setId(user.getId());
        update.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        updateById(update);
    }

    @Override
    public PageVO<UserProfileVO> pageAdminUsers(int pageNum, int pageSize, String keyword, String role, Integer status) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(q -> q.like(User::getUsername, kw)
                    .or().like(User::getNickname, kw)
                    .or().like(User::getEmail, kw));
        }
        if (status != null) {
            wrapper.eq(User::getStatus, status);
        }
        if (role != null && !role.isBlank()) {
            String targetCode = "ADMIN".equalsIgnoreCase(role.trim()) ? "ROLE_ADMIN" : "ROLE_USER";
            SysRole targetRole = sysRoleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                    .eq(SysRole::getRoleCode, targetCode));
            if (targetRole == null) {
                return PageVO.of(List.of(), 0L, safePage, safeSize);
            }
            List<Long> userIds = sysUserRoleMapper.selectList(new LambdaQueryWrapper<SysUserRole>()
                            .eq(SysUserRole::getRoleId, targetRole.getId()))
                    .stream().map(SysUserRole::getUserId).toList();
            if (userIds.isEmpty()) {
                return PageVO.of(List.of(), 0L, safePage, safeSize);
            }
            wrapper.in(User::getId, userIds);
        }
        wrapper.orderByDesc(User::getCreatedAt).orderByDesc(User::getId);
        Page<User> page = page(new Page<>(safePage, safeSize), wrapper);
        List<UserProfileVO> records = new ArrayList<>(page.getRecords().size());
        for (User user : page.getRecords()) {
            records.add(toProfileVO(user));
        }
        return PageVO.of(page, records);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateUserRole(Long id, String role) {
        User current = getCurrentUser();
        if (current.getId().equals(id)) {
            throw new BusinessException(400, "不能修改当前登录管理员自身角色");
        }
        User target = getById(id);
        if (target == null) {
            throw new ResourceNotFoundException("用户", "id", id);
        }
        String roleCode = "ADMIN".equalsIgnoreCase(role) ? "ROLE_ADMIN" : "ROLE_USER";
        SysRole sysRole = sysRoleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleCode, roleCode));
        if (sysRole == null) {
            throw new BusinessException(400, "目标角色不存在: " + roleCode);
        }
        sysUserRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, id));
        SysUserRole mapping = new SysUserRole();
        mapping.setUserId(id);
        mapping.setRoleId(sysRole.getId());
        sysUserRoleMapper.insert(mapping);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateUserStatus(Long id, Integer status) {
        User current = getCurrentUser();
        if (current.getId().equals(id) && status == 0) {
            throw new BusinessException(400, "不能禁用当前登录管理员账号");
        }
        User target = getById(id);
        if (target == null) {
            throw new ResourceNotFoundException("用户", "id", id);
        }
        User update = new User();
        update.setId(id);
        update.setStatus(status);
        updateById(update);
    }

    private UserProfileVO toProfileVO(User user) {
        List<String> roleCodes = baseMapper.findRoleCodesByUserId(user.getId());
        String role = (roleCodes != null && roleCodes.contains("ROLE_ADMIN")) ? "ADMIN" : "USER";
        return new UserProfileVO(
                user.getId(),
                user.getUsername(),
                user.getNickname(),
                user.getEmail(),
                role,
                user.getStatus(),
                user.getCreatedAt()
        );
    }

}
