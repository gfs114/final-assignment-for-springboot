package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface UserMapper extends BaseMapper<User> {

    // 使用当前读，不能沿用鉴权或查询操作人时建立的旧事务快照。
    @Select("""
            SELECT u.id FROM user_roles ur JOIN users u ON u.id = ur.user_id
            WHERE ur.role_id = #{roleId} AND u.deleted = 0 AND u.status = 1
            ORDER BY u.id FOR UPDATE
            """)
    List<Long> lockEnabledAdminIds(@Param("roleId") Long roleId);

    @Select("SELECT r.role_code FROM roles r INNER JOIN user_roles ur ON r.id = ur.role_id WHERE ur.user_id = #{userId}")
    List<String> findRoleCodesByUserId(@Param("userId") Long userId);

    @Select("""
            <script>
            SELECT ur.user_id FROM user_roles ur JOIN roles r ON r.id = ur.role_id
            WHERE r.role_code = 'ROLE_ADMIN' AND ur.user_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<Long> findAdminIds(@Param("ids") List<Long> ids);

    @Select("""
            <script>
            SELECT ur.user_id FROM user_roles ur JOIN roles r ON r.id = ur.role_id
            WHERE r.role_code = #{roleCode} AND ur.user_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<Long> findUserIdsByRoleCode(@Param("roleCode") String roleCode, @Param("ids") List<Long> ids);

    @Select("SELECT COUNT(*) FROM users WHERE username = #{username}")
    long countAllByUsername(@Param("username") String username);

}
