package com.example.backend.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.ArticleReviewDTO;
import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.dto.CreatorArticleSaveDTO;
import com.example.backend.entity.Article;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
import com.example.backend.vo.ArticleReviewLogVO;
import com.example.backend.vo.CreatorStatsVO;

import java.util.List;

/** 评测资讯前台浏览、创作者投稿流转与后台审核发布服务接口。 */
public interface ArticleService extends IService<Article> {

    PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword);

    PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword, String orderBy);

    /** 前台阅读成功后计入浏览量，未发布稿件仅管理员可读。 */
    ArticleDetailVO getArticleDetail(Long id);

    /** 用于后台编辑回填，读取时保持浏览量不变。 */
    ArticleDetailVO getAdminArticleDetail(Long id);

    PageVO<ArticleBriefVO> pageAdminArticles(int pageNum, int pageSize, String category, Integer status, String keyword);

    ArticleDetailVO createArticle(ArticleSaveDTO dto);

    ArticleDetailVO updateArticle(Long id, ArticleSaveDTO dto);

    void deleteArticle(Long id);

    int batchDeleteArticles(List<Long> ids);

    int batchUpdateArticleStatus(List<Long> ids, Integer status);

    /** 创作中心顶部统计：当前登录用户的各状态稿件数与累计阅读量。 */
    CreatorStatsVO getCreatorStats();

    /** 创作中心分页列表：仅返回当前登录用户本人稿件。 */
    PageVO<ArticleBriefVO> pageCreatorArticles(int pageNum, int pageSize, String category, Integer status, String keyword);

    /** 创作中心详情读取：校验作者归属，不增加前台浏览量。 */
    ArticleDetailVO getCreatorArticleDetail(Long id);

    /** 创作者新建稿件：支持存草稿或直接提交管理员审核，禁止直接发布。 */
    ArticleDetailVO createCreatorArticle(CreatorArticleSaveDTO dto);

    /** 创作者更新本人草稿或退回稿件；已发布与审核中稿件禁止直接编辑。 */
    ArticleDetailVO updateCreatorArticle(Long id, CreatorArticleSaveDTO dto);

    /** 将草稿或已退回稿件提交管理员审核。 */
    void submitCreatorArticle(Long id);

    /** 撤回待审核稿件至草稿箱。 */
    void withdrawCreatorArticle(Long id);

    /** 已发布稿件下架退回草稿，用于修改后重新送审（防绕过审核）。 */
    void unpublishCreatorArticle(Long id);

    /** 创作者删除本人草稿或退回稿件。 */
    void deleteCreatorArticle(Long id);

    /** 管理员审核待审投稿，通过即公开发布并刷新缓存与知识库，退回须写明意见。 */
    void reviewArticle(Long id, ArticleReviewDTO dto);

    /** 管理员查看测评投稿审核历史日志。 */
    PageVO<ArticleReviewLogVO> pageArticleReviewLogs(int pageNum, int pageSize);

}
