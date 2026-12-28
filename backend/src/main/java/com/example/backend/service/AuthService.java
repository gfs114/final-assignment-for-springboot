package com.example.backend.service;

import com.example.backend.dto.LoginDTO;
import com.example.backend.dto.RegisterDTO;
import com.example.backend.vo.LoginVO;

import java.util.Map;

/** 认证服务接口，负责账号注册、登录签发令牌及用户名存在性检查。 */
public interface AuthService {

    Map<String, Object> register(RegisterDTO dto);

    /** 签发并登记会话，返回的有效期以毫秒为单位。 */
    LoginVO login(LoginDTO dto);

    /** 仅查询未删除账号，结果不能作为注册时用户名可用的依据。 */
    boolean usernameExists(String username);

}
