package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.PasswordUpdateDTO;
import com.example.backend.dto.UpdateProfileDTO;
import com.example.backend.entity.User;
import com.example.backend.vo.UserProfileVO;

public interface UserService extends IService<User> {

    User getCurrentUser();

    UserProfileVO getProfile();

    UserProfileVO updateProfile(UpdateProfileDTO dto);

    void logout(String tokenId);

    void updatePassword(PasswordUpdateDTO dto);

    PageVO<UserProfileVO> pageAdminUsers(int pageNum, int pageSize, String keyword, String role, Integer status);

    void updateUserRole(Long id, String role);

    void updateUserStatus(Long id, Integer status);

}
