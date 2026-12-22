package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.dto.CheckUsernameDTO;
import com.example.backend.dto.LoginDTO;
import com.example.backend.dto.RegisterDTO;
import com.example.backend.service.AuthService;
import com.example.backend.vo.LoginVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 用户名预检查仅供分步登录提示，登录凭据由认证服务独立校验。 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    public JsonResult<Map<String, Object>> register(@Valid @RequestBody RegisterDTO dto) {
        return JsonResult.success("注册成功", authService.register(dto));
    }

    @PostMapping("/login")
    public JsonResult<LoginVO> login(@Valid @RequestBody LoginDTO dto) {
        return JsonResult.success("登录成功", authService.login(dto));
    }

    @PostMapping("/check-username")
    public JsonResult<Map<String, Boolean>> checkUsername(@Valid @RequestBody(required = false) CheckUsernameDTO dto) {
        String username = dto != null ? dto.getUsername() : null;
        return JsonResult.success("ok", Map.of("exists", authService.usernameExists(username)));
    }

}
