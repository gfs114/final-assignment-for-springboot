package com.example.backend.mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.vo.AdminLogSummaryVO;
import com.example.backend.vo.AdminLogVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/** 全站管理端操作审计日志 Mapper，基于既有 admin_action_logs 表提供多维检索、统计与历史清理。 */
@Mapper
public interface AdminLogMapper {

    /** 分页检索操作日志，按模块自动关联文章标题或纠错设备摘要供后台可读展示。 */
    @Select("""
            <script>
            SELECT l.id,
                   l.operator_id,
                   COALESCE(op.username, CONCAT('uid#', l.operator_id)) AS operator_username,
                   COALESCE(op.nickname, op.username, '管理员') AS operator_nickname,
                   l.target_type,
                   l.target_id,
                   CASE l.target_type
                       WHEN 'AI_CONFIG' THEN 'AI 引擎与运行配置'
                       WHEN 'KNOWLEDGE_DOC' THEN COALESCE(kb.title, CONCAT('知识文档 #', l.target_id))
                       WHEN 'SYSTEM_LOG' THEN '系统日志管理'
                       WHEN 'ARTICLE_SUBMISSION' THEN COALESCE(a.title, CONCAT('文章 #', l.target_id))
                       WHEN 'DEVICE_CORRECTION' THEN COALESCE(CONCAT(d.name, '（', dc.field_key, '）'), CONCAT('纠错工单 #', l.target_id))
                       ELSE CONCAT(l.target_type, ' #', l.target_id)
                   END AS target_summary,
                   l.action,
                   l.reason,
                   l.created_at
              FROM admin_action_logs l
              LEFT JOIN users op ON op.id = l.operator_id
              LEFT JOIN ai_knowledge_docs kb ON l.target_type = 'KNOWLEDGE_DOC' AND kb.id = l.target_id
              LEFT JOIN articles a ON l.target_type = 'ARTICLE_SUBMISSION' AND a.id = l.target_id
              LEFT JOIN device_corrections dc ON l.target_type = 'DEVICE_CORRECTION' AND dc.id = l.target_id
              LEFT JOIN devices d ON d.id = dc.device_id
            <where>
              <if test="targetType != null and targetType != ''">
                AND l.target_type = #{targetType}
              </if>
              <if test="action != null and action != ''">
                AND l.action = #{action}
              </if>
              <if test="startTime != null">
                AND l.created_at &gt;= #{startTime}
              </if>
              <if test="endTime != null">
                AND l.created_at &lt; #{endTime}
              </if>
              <if test="keyword != null and keyword != ''">
                AND (
                  op.username LIKE CONCAT('%', #{keyword}, '%')
                  OR op.nickname LIKE CONCAT('%', #{keyword}, '%')
                  OR l.reason LIKE CONCAT('%', #{keyword}, '%')
                  OR l.action LIKE CONCAT('%', #{keyword}, '%')
                  OR a.title LIKE CONCAT('%', #{keyword}, '%')
                  OR kb.title LIKE CONCAT('%', #{keyword}, '%')
                  OR d.name LIKE CONCAT('%', #{keyword}, '%')
                )
              </if>
            </where>
             ORDER BY l.id DESC
            </script>
            """)
    Page<AdminLogVO> selectAdminLogPage(
            Page<AdminLogVO> page,
            @Param("targetType") String targetType,
            @Param("action") String action,
            @Param("keyword") String keyword,
            @Param("startTime") LocalDateTime startTime,
            @Param("endTime") LocalDateTime endTime
    );

    @Select("SELECT COUNT(*) FROM admin_action_logs")
    long countTotalLogs();

    @Select("SELECT COUNT(*) FROM admin_action_logs WHERE created_at >= #{since}")
    long countLogsSince(@Param("since") LocalDateTime since);

    @Select("SELECT COUNT(DISTINCT operator_id) FROM admin_action_logs WHERE created_at >= #{since}")
    long countActiveOperatorsSince(@Param("since") LocalDateTime since);

    @Select("""
            SELECT target_type, COUNT(*) AS count
              FROM admin_action_logs
             GROUP BY target_type
             ORDER BY count DESC, target_type ASC
            """)
    List<AdminLogSummaryVO.ModuleCount> selectModuleCounts();

    @Select("SELECT DISTINCT action FROM admin_action_logs ORDER BY action ASC")
    List<String> selectDistinctActions();

    @Delete("DELETE FROM admin_action_logs WHERE created_at < #{cutoff}")
    int deleteLogsBefore(@Param("cutoff") LocalDateTime cutoff);

    @Insert("""
            INSERT INTO admin_action_logs (operator_id, target_type, target_id, action, reason)
            VALUES (#{operatorId}, 'SYSTEM_LOG', 0, #{action}, #{reason})
            """)
    int insertSystemLog(@Param("operatorId") Long operatorId,
                        @Param("action") String action,
                        @Param("reason") String reason);

}
