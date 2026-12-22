package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.UserPageQueryDTO;
import com.example.backend.dto.UserRoleDTO;
import com.example.backend.dto.UserStatusDTO;
import com.example.backend.service.UserService;
import com.example.backend.vo.UserProfileVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

/** 管理员可调整其他账号的角色和启用状态，个人资料修改由当前用户接口处理。 */
@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminUserController {

    private final UserService userService;

    @GetMapping
    public JsonResult<PageVO<UserProfileVO>> listUsers(@Valid @ModelAttribute UserPageQueryDTO query) {
        return JsonResult.success("查询成功", userService.pageAdminUsers(
                query.getPageNum(), query.getPageSize(), query.getKeyword(), query.getRole(), query.getStatus()));
    }

    @PutMapping("/{id}/role")
    public JsonResult<Void> updateUserRole(@PathVariable Long id, @Valid @RequestBody UserRoleDTO dto) {
        userService.updateUserRole(id, dto.getRole());
        return JsonResult.success("角色更新成功");
    }

    @PutMapping("/{id}/status")
    public JsonResult<Void> updateUserStatus(@PathVariable Long id, @Valid @RequestBody UserStatusDTO dto) {
        userService.updateUserStatus(id, dto.getStatus());
        return JsonResult.success("状态更新成功");
    }

}
