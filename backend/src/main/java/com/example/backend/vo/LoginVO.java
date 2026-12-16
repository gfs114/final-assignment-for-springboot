package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginVO {

    private String token;
    private Long userId;
    private String username;
    private String nickname;
    private String role;
    private List<String> authorities;
    private Long expiresIn;

    public LoginVO(String token, Long userId, String username, String nickname, String role, List<String> authorities) {
        this(token, userId, username, nickname, role, authorities, null);
    }

}
