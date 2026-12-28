package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.entity.AiKnowledgeDoc;
import com.example.backend.vo.AdminKnowledgeDocVO;
import com.example.backend.vo.AdminKnowledgeSummaryVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Options;

import java.util.List;

/** AI RAG 自定义知识库文档持久层，支持后台分页查询、分类统计与操作审计写入。 */
@Mapper
public interface AiKnowledgeDocMapper extends BaseMapper<AiKnowledgeDoc> {

    // 同一实例也要在检索返回前读取共享版本，避免沿用 MyBatis 会话缓存。
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT revision FROM ai_knowledge_revision WHERE id = 1")
    long currentRevision();

    @Update("UPDATE ai_knowledge_revision SET revision = revision + 1 WHERE id = 1")
    int advanceRevision();

    /** 后台分页查询自定义知识文档，按更新时间倒序返回并附带更新人昵称与字符数。 */
    @Select("""
            <script>
            SELECT d.id,
                   d.title,
                   d.category,
                   d.tags,
                   d.source_filename,
                   d.content,
                   CASE WHEN d.enabled = 1 THEN TRUE ELSE FALSE END AS enabled,
                   CHAR_LENGTH(d.content) AS char_count,
                   d.updated_by,
                   COALESCE(u.nickname, u.username, '系统预置') AS updated_by_nickname,
                   d.created_at,
                   d.updated_at
              FROM ai_knowledge_docs d
              LEFT JOIN users u ON u.id = d.updated_by
             WHERE d.deleted = 0
              <if test="category != null and category != ''">
                AND d.category = #{category}
              </if>
              <if test="enabled != null">
                AND d.enabled = #{enabled}
              </if>
              <if test="keyword != null and keyword != ''">
                AND (
                  d.title LIKE CONCAT('%', #{keyword}, '%')
                  OR d.tags LIKE CONCAT('%', #{keyword}, '%')
                  OR d.source_filename LIKE CONCAT('%', #{keyword}, '%')
                  OR d.content LIKE CONCAT('%', #{keyword}, '%')
                )
              </if>
             ORDER BY d.updated_at DESC, d.id DESC
            </script>
            """)
    Page<AdminKnowledgeDocVO> selectAdminDocPage(
            Page<AdminKnowledgeDocVO> page,
            @Param("category") String category,
            @Param("enabled") Integer enabled,
            @Param("keyword") String keyword
    );

    @Select("""
            SELECT d.id,
                   d.title,
                   d.category,
                   d.tags,
                   d.source_filename,
                   d.content,
                   CASE WHEN d.enabled = 1 THEN TRUE ELSE FALSE END AS enabled,
                   CHAR_LENGTH(d.content) AS char_count,
                   d.updated_by,
                   COALESCE(u.nickname, u.username, '系统预置') AS updated_by_nickname,
                   d.created_at,
                   d.updated_at
              FROM ai_knowledge_docs d
              LEFT JOIN users u ON u.id = d.updated_by
             WHERE d.deleted = 0 AND d.id = #{id}
            """)
    AdminKnowledgeDocVO selectAdminDocById(@Param("id") Long id);

    @Select("""
            SELECT category, COUNT(*) AS count
              FROM ai_knowledge_docs
             WHERE deleted = 0
             GROUP BY category
             ORDER BY count DESC, category ASC
            """)
    List<AdminKnowledgeSummaryVO.CategoryCount> selectCategoryCounts();

    /** 将知识文档的增删改、导入与启停变更写入全站 admin_action_logs 审计表。 */
    @Insert("""
            INSERT INTO admin_action_logs (operator_id, target_type, target_id, action, reason)
            VALUES (#{operatorId}, 'KNOWLEDGE_DOC', #{targetId}, #{action}, #{reason})
            """)
    int insertKnowledgeAuditLog(@Param("operatorId") Long operatorId,
                                @Param("targetId") Long targetId,
                                @Param("action") String action,
                                @Param("reason") String reason);

}
