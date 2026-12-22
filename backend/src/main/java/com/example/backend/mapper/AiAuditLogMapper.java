package com.example.backend.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 将 AI 引擎切换与知识库重建记录写入既有 admin_action_logs 审计表（target_type = AI_CONFIG）。 */
@Mapper
public interface AiAuditLogMapper {

    @Insert("""
            INSERT INTO admin_action_logs (operator_id, target_type, target_id, action, reason)
            VALUES (#{operatorId}, 'AI_CONFIG', 0, #{action}, #{reason})
            """)
    int insertAiActionLog(@Param("operatorId") Long operatorId,
                          @Param("action") String action,
                          @Param("reason") String reason);

}
