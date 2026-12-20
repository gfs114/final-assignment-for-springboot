package com.example.backend.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 仅登记 JWT 的随机编号和到期时间，退出时按编号撤销，改密时按账号撤销。 */
@Mapper
public interface UserTokenMapper {

    @Insert("INSERT INTO user_tokens(user_id, token_id, expires_at) VALUES(#{userId}, #{tokenId}, #{expiresAt})")
    void register(@Param("userId") Long userId, @Param("tokenId") String tokenId, @Param("expiresAt") long expiresAt);

    @Select("SELECT EXISTS(SELECT 1 FROM user_tokens t JOIN users u ON u.id = t.user_id " +
            "WHERE t.token_id = #{tokenId} AND u.username = #{username} AND t.expires_at > #{now})")
    boolean isActive(@Param("tokenId") String tokenId, @Param("username") String username, @Param("now") long now);

    @Delete("DELETE FROM user_tokens WHERE token_id = #{tokenId}")
    void revoke(@Param("tokenId") String tokenId);

    @Delete("DELETE FROM user_tokens WHERE user_id = #{userId}")
    void revokeAll(@Param("userId") Long userId);

    @Delete("DELETE FROM user_tokens WHERE expires_at <= #{now} LIMIT 100")
    void removeExpired(@Param("now") long now);
}
