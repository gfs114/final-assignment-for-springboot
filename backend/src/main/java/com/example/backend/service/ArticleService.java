package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.entity.Article;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;

import java.util.List;

public interface ArticleService extends IService<Article> {

    PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword);

    PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword, String orderBy);

    ArticleDetailVO getArticleDetail(Long id);

    ArticleDetailVO getAdminArticleDetail(Long id);

    PageVO<ArticleBriefVO> pageAdminArticles(int pageNum, int pageSize, String category, Integer status, String keyword);

    ArticleDetailVO createArticle(ArticleSaveDTO dto);

    ArticleDetailVO updateArticle(Long id, ArticleSaveDTO dto);

    void deleteArticle(Long id);

    int batchDeleteArticles(List<Long> ids);

    int batchUpdateArticleStatus(List<Long> ids, Integer status);

}
