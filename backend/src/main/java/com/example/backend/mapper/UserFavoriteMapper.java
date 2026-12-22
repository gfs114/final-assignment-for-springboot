package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.UserFavorite;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 用户收藏数据访问层，包含与收藏写操作同事务执行的持久化版本号与当前读行锁查询。 */
@Mapper
public interface UserFavoriteMapper extends BaseMapper<UserFavorite> {

    @Select("SELECT version FROM user_favorite_versions WHERE user_id = #{userId} AND device_id = #{deviceId}")
    Long selectVersion(@Param("userId") Long userId, @Param("deviceId") Long deviceId);

    @Insert("INSERT IGNORE INTO user_favorite_versions (user_id, device_id, version) VALUES (#{userId}, #{deviceId}, 0)")
    int ensureVersionRow(@Param("userId") Long userId, @Param("deviceId") Long deviceId);

    @Select("SELECT version FROM user_favorite_versions WHERE user_id = #{userId} AND device_id = #{deviceId} FOR UPDATE")
    Long lockVersionForUpdate(@Param("userId") Long userId, @Param("deviceId") Long deviceId);

    @Update("UPDATE user_favorite_versions SET version = version + 1 WHERE user_id = #{userId} AND device_id = #{deviceId}")
    int incrementVersion(@Param("userId") Long userId, @Param("deviceId") Long deviceId);

    // 在 InnoDB REPEATABLE READ 下使用当前读读取最新已提交收藏记录，避免早期普通查询建立的快照造成并发陈旧读。
    @Select("SELECT id, user_id, device_id, created_at FROM user_favorites WHERE user_id = #{userId} AND device_id = #{deviceId} LIMIT 1 FOR UPDATE")
    UserFavorite lockExistingForUpdate(@Param("userId") Long userId, @Param("deviceId") Long deviceId);

}
