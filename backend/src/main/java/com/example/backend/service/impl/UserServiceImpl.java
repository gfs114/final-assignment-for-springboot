package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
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
import com.example.backend.mapper.UserTokenMapper;
import com.example.backend.service.UserService;
import com.example.backend.vo.UserProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 用户管理业务实现，负责当前登录用户上下文解析、个人资料/密码修改以及后台角色与启停控制。
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    private final SysRoleMapper sysRoleMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final UserTokenMapper userTokenMapper;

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
        // 显式写入 NULL 才能清空邮箱，按实体更新时默认会跳过空字段。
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
        // 更新密码和撤销全部会话必须同时提交，防止改密后其他设备继续使用旧令牌。
        update.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        updateById(update);
        userTokenMapper.revokeAll(user.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void logout(String tokenId) {
        userTokenMapper.revoke(tokenId);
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
            // 与登录、资料页的角色判定一致：优先级 ADMIN > REVIEWER > USER，缺少角色记录按普通用户处理。
            String admins = "SELECT ur.user_id FROM user_roles ur JOIN roles r ON r.id = ur.role_id "
                    + "WHERE r.role_code = 'ROLE_ADMIN'";
            String reviewers = "SELECT ur.user_id FROM user_roles ur JOIN roles r ON r.id = ur.role_id "
                    + "WHERE r.role_code = 'ROLE_REVIEWER'";
            String targetRole = role.trim().toUpperCase();
            if ("ADMIN".equals(targetRole)) {
                wrapper.inSql(User::getId, admins);
            } else if ("REVIEWER".equals(targetRole)) {
                wrapper.notInSql(User::getId, admins).inSql(User::getId, reviewers);
            } else {
                wrapper.notInSql(User::getId, admins).notInSql(User::getId, reviewers);
            }
        }
        wrapper.orderByDesc(User::getCreatedAt).orderByDesc(User::getId);
        Page<User> page = page(new Page<>(safePage, safeSize), wrapper);
        // 当前页批量查询管理员与认证测评人集合，避免逐行回表查角色。
        List<Long> ids = page.getRecords().stream().map(User::getId).toList();
        Set<Long> admins = ids.isEmpty() ? Set.of() : new HashSet<>(baseMapper.findAdminIds(ids));
        Set<Long> reviewers = ids.isEmpty() ? Set.of() : new HashSet<>(baseMapper.findUserIdsByRoleCode("ROLE_REVIEWER", ids));
        List<UserProfileVO> records = page.getRecords().stream()
                .map(user -> {
                    String resolved = admins.contains(user.getId())
                            ? "ADMIN"
                            : (reviewers.contains(user.getId()) ? "REVIEWER" : "USER");
                    return toProfileVO(user, resolved);
                }).toList();
        return PageVO.of(page, records);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateUserRole(Long id, String role) {
        User current = getCurrentUser();
        // 禁止管理员自行降权，避免在当前会话中失去管理入口。
        if (current.getId().equals(id)) {
            throw new BusinessException(400, "不能修改当前登录管理员自身角色");
        }
        lockAdminChange(current.getId(), "ADMIN".equalsIgnoreCase(role) ? null : id);
        User target = getById(id);
        if (target == null) {
            throw new ResourceNotFoundException("用户", "id", id);
        }
        String normalizedRole = role == null ? "USER" : role.trim().toUpperCase();
        String roleCode = switch (normalizedRole) {
            case "ADMIN" -> "ROLE_ADMIN";
            case "REVIEWER" -> "ROLE_REVIEWER";
            default -> "ROLE_USER";
        };
        SysRole sysRole = sysRoleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleCode, roleCode));
        if (sysRole == null) {
            throw new BusinessException(400, "目标角色不存在: " + roleCode);
        }
        // 角色调整采用整体替换，新增关联失败时由事务恢复原角色。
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
        lockAdminChange(current.getId(), status == 0 ? id : null);
        User target = getById(id);
        if (target == null) {
            throw new ResourceNotFoundException("用户", "id", id);
        }
        User update = new User();
        update.setId(id);
        update.setStatus(status);
        updateById(update);
        // 禁用时同时撤销全部会话，避免重新启用后旧令牌恢复有效。
        if (status == 0) {
            userTokenMapper.revokeAll(id);
        }
    }

    // 角色调整和账号启停共用管理员角色行作为互斥锁，等候期间操作人也可能已被降权。
    private void lockAdminChange(Long operatorId, Long removedAdminId) {
        SysRole admin = sysRoleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleCode, "ROLE_ADMIN").last("FOR UPDATE"));
        if (admin == null) {
            throw new BusinessException(409, "管理员角色不存在，请核对角色配置");
        }
        List<Long> enabled = baseMapper.lockEnabledAdminIds(admin.getId());
        if (removedAdminId != null && enabled.size() == 1 && enabled.contains(removedAdminId)) {
            throw new BusinessException(409, "至少保留一名启用中的管理员");
        }
        if (!enabled.contains(operatorId)) {
            throw new BusinessException(403, "当前账号的管理权限已变化，请重新登录");
        }
    }

    private UserProfileVO toProfileVO(User user) {
        List<String> roleCodes = baseMapper.findRoleCodesByUserId(user.getId());
        String role = "USER";
        if (roleCodes != null) {
            if (roleCodes.contains("ROLE_ADMIN")) {
                role = "ADMIN";
            } else if (roleCodes.contains("ROLE_REVIEWER")) {
                role = "REVIEWER";
            }
        }
        return toProfileVO(user, role);
    }

    private UserProfileVO toProfileVO(User user, String role) {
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
