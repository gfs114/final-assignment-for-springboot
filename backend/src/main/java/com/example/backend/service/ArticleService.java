package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.entity.Article;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;

public interface ArticleService extends IService<Article> {

    PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword);

    ArticleDetailVO getArticleDetail(Long id);

    PageVO<ArticleBriefVO> pageAdminArticles(int pageNum, int pageSize, String category, Integer status, String keyword);

    ArticleDetailVO createArticle(ArticleSaveDTO dto);

    ArticleDetailVO updateArticle(Long id, ArticleSaveDTO dto);

    void deleteArticle(Long id);

}
