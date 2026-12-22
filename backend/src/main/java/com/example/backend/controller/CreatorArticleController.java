package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.CreatorArticlePageQueryDTO;
import com.example.backend.dto.CreatorArticleSaveDTO;
import com.example.backend.service.ArticleService;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
import com.example.backend.vo.CreatorStatsVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 创作中心接口（/api/creator/**）：向全站已登录用户开放投稿与稿件生命周期管理，所有写操作均强制校验本人归属与状态流转。
 */
@RestController
@RequestMapping("/api/creator")
@RequiredArgsConstructor
public class CreatorArticleController {

    private final ArticleService articleService;

    @GetMapping("/stats")
    public JsonResult<CreatorStatsVO> stats() {
        return JsonResult.success("查询成功", articleService.getCreatorStats());
    }

    @GetMapping("/articles")
    public JsonResult<PageVO<ArticleBriefVO>> listArticles(@Valid @ModelAttribute CreatorArticlePageQueryDTO query) {
        return JsonResult.success("查询成功", articleService.pageCreatorArticles(
                query.getPageNum(), query.getPageSize(), query.getCategory(), query.getStatus(), query.getKeyword()));
    }

    @GetMapping("/articles/{id}")
    public JsonResult<ArticleDetailVO> getArticle(@PathVariable Long id) {
        return JsonResult.success("查询成功", articleService.getCreatorArticleDetail(id));
    }

    @PostMapping("/articles")
    public JsonResult<ArticleDetailVO> createArticle(@Valid @RequestBody CreatorArticleSaveDTO dto) {
        String msg = Boolean.TRUE.equals(dto.getSubmit()) ? "稿件已提交管理员审核" : "草稿保存成功";
        return JsonResult.success(msg, articleService.createCreatorArticle(dto));
    }

    @PutMapping("/articles/{id}")
    public JsonResult<ArticleDetailVO> updateArticle(@PathVariable Long id,
                                                     @Valid @RequestBody CreatorArticleSaveDTO dto) {
        String msg = Boolean.TRUE.equals(dto.getSubmit()) ? "稿件已重新提交审核" : "草稿更新成功";
        return JsonResult.success(msg, articleService.updateCreatorArticle(id, dto));
    }

    @PutMapping("/articles/{id}/submit")
    public JsonResult<Void> submitArticle(@PathVariable Long id) {
        articleService.submitCreatorArticle(id);
        return JsonResult.success("稿件已提交管理员审核");
    }

    @PutMapping("/articles/{id}/withdraw")
    public JsonResult<Void> withdrawArticle(@PathVariable Long id) {
        articleService.withdrawCreatorArticle(id);
        return JsonResult.success("已撤回至草稿箱");
    }

    @PutMapping("/articles/{id}/unpublish")
    public JsonResult<Void> unpublishArticle(@PathVariable Long id) {
        articleService.unpublishCreatorArticle(id);
        return JsonResult.success("已下架并退回草稿箱，修改后可重新送审");
    }

    @DeleteMapping("/articles/{id}")
    public JsonResult<Void> deleteArticle(@PathVariable Long id) {
        articleService.deleteCreatorArticle(id);
        return JsonResult.success("草稿已删除");
    }

}
