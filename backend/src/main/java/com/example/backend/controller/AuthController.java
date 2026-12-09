package com.example.backend.controller;

import com.example.backend.common.JsonResult;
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
    public JsonResult<Map<String, Boolean>> checkUsername(@RequestBody(required = false) Map<String, String> body) {
        String username = body != null ? body.get("username") : null;
        return JsonResult.success("ok", Map.of("exists", authService.usernameExists(username)));
    }

}
