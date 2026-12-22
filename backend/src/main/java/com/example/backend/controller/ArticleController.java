package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.ArticlePageQueryDTO;
import com.example.backend.service.ArticleService;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

/** 前台列表只展示已发布文章，详情请求会计入阅读量，后台编辑使用独立查询。 */
@RestController
@RequestMapping("/api/articles")
@RequiredArgsConstructor
public class ArticleController {

    private final ArticleService articleService;

    @GetMapping
    public JsonResult<PageVO<ArticleBriefVO>> pageArticles(@Valid @ModelAttribute ArticlePageQueryDTO query) {
        return JsonResult.success("查询成功", articleService.pagePublicArticles(
                query.getPageNum(), query.getPageSize(), query.getCategory(), query.getKeyword(), query.getOrderBy()));
    }

    @GetMapping("/{id}")
    public JsonResult<ArticleDetailVO> getArticleDetail(@PathVariable Long id) {
        return JsonResult.success("查询成功", articleService.getArticleDetail(id));
    }

}
