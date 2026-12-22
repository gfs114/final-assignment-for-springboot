package com.example.backend.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CheckUsernameDTO {

    @Size(max = 32, message = "用户名长度不能超过 32 个字符")
    private String username;

    // 预检查允许空值，沿用未找到账号的提示，正式登录仍校验必填。
    public void setUsername(String username) {
        this.username = username == null ? null : username.trim();
    }
}
