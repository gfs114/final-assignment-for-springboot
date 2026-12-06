package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminUserController {

    private final UserService userService;

    @GetMapping
    public JsonResult<PageVO<UserProfileVO>> listUsers(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Integer status) {
        return JsonResult.success("查询成功", userService.pageAdminUsers(pageNum, pageSize, keyword, role, status));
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
