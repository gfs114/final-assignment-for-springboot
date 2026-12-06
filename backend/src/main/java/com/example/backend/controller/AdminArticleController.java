package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.service.ArticleService;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/articles")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminArticleController {

    private final ArticleService articleService;

    @GetMapping
    public JsonResult<PageVO<ArticleBriefVO>> listArticles(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword) {
        return JsonResult.success("查询成功", articleService.pageAdminArticles(pageNum, pageSize, category, status, keyword));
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

}
