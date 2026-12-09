package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.service.ArticleService;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/articles")
@RequiredArgsConstructor
public class ArticleController {

    private final ArticleService articleService;

    @GetMapping
    public JsonResult<PageVO<ArticleBriefVO>> pageArticles(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String orderBy) {
        return JsonResult.success("查询成功", articleService.pagePublicArticles(pageNum, pageSize, category, keyword, orderBy));
    }

    @GetMapping("/{id}")
    public JsonResult<ArticleDetailVO> getArticleDetail(@PathVariable Long id) {
        return JsonResult.success("查询成功", articleService.getArticleDetail(id));
    }

}
