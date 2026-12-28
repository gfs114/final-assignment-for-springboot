package com.example.backend.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.PasswordUpdateDTO;
import com.example.backend.dto.UpdateProfileDTO;
import com.example.backend.entity.User;
import com.example.backend.vo.UserProfileVO;

/** 用户资料、会话注销、密码修改及后台用户角色/状态管理服务接口。 */
public interface UserService extends IService<User> {

    User getCurrentUser();

    UserProfileVO getProfile();

    UserProfileVO updateProfile(UpdateProfileDTO dto);

    /** 只撤销指定会话，其他设备上的登录保持有效。 */
    void logout(String tokenId);

    /** 密码修改成功后撤销该账号的全部会话，当前设备也需重新登录。 */
    void updatePassword(PasswordUpdateDTO dto);

    PageVO<UserProfileVO> pageAdminUsers(int pageNum, int pageSize, String keyword, String role, Integer status);

    void updateUserRole(Long id, String role);

    void updateUserStatus(Long id, Integer status);

}
