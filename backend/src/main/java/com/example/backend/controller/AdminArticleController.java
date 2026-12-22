package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminArticlePageQueryDTO;
import com.example.backend.dto.ArticleBatchStatusDTO;
import com.example.backend.dto.ArticleReviewDTO;
import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.dto.BatchIdsDTO;
import com.example.backend.dto.PageQueryDTO;
import com.example.backend.service.ArticleService;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
import com.example.backend.vo.ArticleReviewLogVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端评测资讯维护接口，支持分页检索、后台编辑详情读取（不计浏览量）以及批量上下架/删除。
 */
@RestController
@RequestMapping("/api/admin/articles")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminArticleController {

    private final ArticleService articleService;

    @GetMapping
    public JsonResult<PageVO<ArticleBriefVO>> listArticles(@Valid @ModelAttribute AdminArticlePageQueryDTO query) {
        return JsonResult.success("查询成功", articleService.pageAdminArticles(
                query.getPageNum(), query.getPageSize(), query.getCategory(), query.getStatus(), query.getKeyword()));
    }

    @GetMapping("/{id}")
    public JsonResult<ArticleDetailVO> getArticle(@PathVariable Long id) {
        return JsonResult.success("查询成功", articleService.getAdminArticleDetail(id));
    }

    @PostMapping
    public JsonResult<ArticleDetailVO> createArticle(@Valid @RequestBody ArticleSaveDTO dto) {
        return JsonResult.success("创建成功", articleService.createArticle(dto));
    }

    @PutMapping("/{id}")
    public JsonResult<ArticleDetailVO> updateArticle(@PathVariable Long id, @Valid @RequestBody ArticleSaveDTO dto) {
        return JsonResult.success("更新成功", articleService.updateArticle(id, dto));
    }

    @DeleteMapping("/{id}")
    public JsonResult<Void> deleteArticle(@PathVariable Long id) {
        articleService.deleteArticle(id);
        return JsonResult.success("删除成功");
    }

    @DeleteMapping("/batch")
    public JsonResult<Map<String, Integer>> batchDeleteArticles(@Valid @RequestBody BatchIdsDTO dto) {
        int deletedCount = articleService.batchDeleteArticles(dto.getIds());
        return JsonResult.success("批量删除成功", Map.of("deletedCount", deletedCount));
    }

    @PutMapping("/batch/status")
    public JsonResult<Map<String, Integer>> batchUpdateArticleStatus(@Valid @RequestBody ArticleBatchStatusDTO dto) {
        int updatedCount = articleService.batchUpdateArticleStatus(dto.getIds(), dto.getStatus());
        return JsonResult.success("批量更新成功", Map.of("updatedCount", updatedCount));
    }

    @PutMapping("/{id}/review")
    public JsonResult<Void> reviewArticle(@PathVariable Long id, @Valid @RequestBody ArticleReviewDTO dto) {
        articleService.reviewArticle(id, dto);
        return JsonResult.success(Boolean.TRUE.equals(dto.getApproved()) ? "已审核通过并发布" : "已退回创作者修改");
    }

    @GetMapping("/review-logs")
    public JsonResult<PageVO<ArticleReviewLogVO>> listReviewLogs(@Valid @ModelAttribute PageQueryDTO query) {
        return JsonResult.success("查询成功", articleService.pageArticleReviewLogs(query.getPageNum(), query.getPageSize()));
    }

}
