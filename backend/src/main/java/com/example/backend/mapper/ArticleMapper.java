package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.entity.Article;
import com.example.backend.vo.ArticleReviewLogVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ArticleMapper extends BaseMapper<Article> {

    // 显式保留 updated_at 原值，避免 MySQL ON UPDATE CURRENT_TIMESTAMP 因阅读计数误改后台“最近更新”排序
    @Update("UPDATE articles SET view_count = view_count + 1, updated_at = updated_at WHERE id = #{id} AND deleted = 0")
    int incrementViewCount(@Param("id") Long id);

    /** 行级悲观锁读取有效文章，用于投稿提交、撤回、下架重编与管理员审校的并发保护。 */
    @Select("SELECT * FROM articles WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    Article lockActiveById(@Param("id") Long id);

    /** 复用管理员操作日志表记录测评投稿审核轨迹。 */
    @Insert("""
            INSERT INTO admin_action_logs (operator_id, target_type, target_id, action, reason)
            VALUES (#{operatorId}, 'ARTICLE_SUBMISSION', #{articleId}, #{action}, #{reason})
            """)
    int insertReviewLog(@Param("operatorId") Long operatorId, @Param("articleId") Long articleId,
                        @Param("action") String action, @Param("reason") String reason);

    /** 分页查询测评投稿审核日志，关联文章标题、作者与审核管理员昵称。 */
    @Select("""
            SELECT l.id AS log_id,
                   l.target_id AS article_id,
                   COALESCE(a.title, CONCAT('已删除稿件 #', l.target_id)) AS article_title,
                   a.author_id,
                   COALESCE(au.nickname, au.username, '未知创作者') AS author_nickname,
                   l.operator_id,
                   COALESCE(op.nickname, op.username, '管理员') AS operator_nickname,
                   l.action,
                   l.reason,
                   l.created_at
              FROM admin_action_logs l
              LEFT JOIN articles a ON a.id = l.target_id
              LEFT JOIN users au ON au.id = a.author_id
              LEFT JOIN users op ON op.id = l.operator_id
             WHERE l.target_type = 'ARTICLE_SUBMISSION'
             ORDER BY l.id DESC
            """)
    Page<ArticleReviewLogVO> selectReviewLogs(Page<ArticleReviewLogVO> page);

}
