package com.example.backend.service;

import com.example.backend.dto.LoginDTO;
import com.example.backend.dto.RegisterDTO;
import com.example.backend.vo.LoginVO;

import java.util.Map;

public interface AuthService {

    Map<String, Object> register(RegisterDTO dto);

    LoginVO login(LoginDTO dto);

    boolean usernameExists(String username);

}
