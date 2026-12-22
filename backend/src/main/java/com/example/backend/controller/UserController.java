package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.dto.PasswordUpdateDTO;
import com.example.backend.dto.UpdateProfileDTO;
import com.example.backend.service.UserService;
import com.example.backend.vo.UserProfileVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 个人资料和密码操作使用当前登录身份，退出时只撤销请求携带的会话。 */
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping("/profile")
    public JsonResult<UserProfileVO> getProfile() {
        return JsonResult.success("查询成功", userService.getProfile());
    }

    @PutMapping("/profile")
    public JsonResult<UserProfileVO> updateProfile(@Valid @RequestBody UpdateProfileDTO dto) {
        return JsonResult.success("资料修改成功", userService.updateProfile(dto));
    }

    @PutMapping("/password")
    public JsonResult<Void> updatePassword(@Valid @RequestBody PasswordUpdateDTO dto) {
        userService.updatePassword(dto);
        return JsonResult.success("密码修改成功");
    }

    @PostMapping("/logout")
    public JsonResult<Void> logout(@RequestAttribute("jwtTokenId") String tokenId) {
        userService.logout(tokenId);
        return JsonResult.success("退出成功");
    }

}
