package com.example.backend.mapper;

import com.example.backend.vo.AiAuditLogVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 将 AI 引擎切换、运行参数更新与知识库重建记录写入并查询既有 admin_action_logs 审计表（target_type = AI_CONFIG）。 */
@Mapper
public interface AiAuditLogMapper {

    @Insert("""
            INSERT INTO admin_action_logs (operator_id, target_type, target_id, action, reason)
            VALUES (#{operatorId}, 'AI_CONFIG', 0, #{action}, #{reason})
            """)
    int insertAiActionLog(@Param("operatorId") Long operatorId,
                          @Param("action") String action,
                          @Param("reason") String reason);

    /** 查询最近若干条 AI 管理变更记录，关联管理员昵称供管理台审计回溯。 */
    @Select("""
            SELECT l.id AS log_id,
                   l.operator_id,
                   COALESCE(op.nickname, op.username, '管理员') AS operator_nickname,
                   l.action,
                   l.reason,
                   l.created_at
              FROM admin_action_logs l
              LEFT JOIN users op ON op.id = l.operator_id
             WHERE l.target_type = 'AI_CONFIG'
             ORDER BY l.id DESC
             LIMIT #{limit}
            """)
    List<AiAuditLogVO> selectRecentAiActionLogs(@Param("limit") int limit);

}
