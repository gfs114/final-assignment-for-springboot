package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.entity.Article;
import com.example.backend.entity.Device;
import com.example.backend.entity.User;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.service.ArticleService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.vo.ArticleAdjacentVO;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
import com.example.backend.vo.DeviceBriefVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 评测资讯业务实现，负责前台分页阅读、相邻篇导航、浏览量统计及后台全量 CRUD 与批量操作。
 */
@Service
@RequiredArgsConstructor
public class ArticleServiceImpl extends ServiceImpl<ArticleMapper, Article> implements ArticleService {

    private final DeviceMapper deviceMapper;
    private final DeviceService deviceService;
    private final UserService userService;

    @Override
    public PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword) {
        return pagePublicArticles(pageNum, pageSize, category, keyword, null);
    }

    @Override
    public PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword, String orderBy) {
        return pageArticlesInternal(pageNum, pageSize, category, 1, keyword, orderBy);
    }

    /**
     * 获取前台文章详情并递增浏览量；草稿仅管理员可见。
     */
    @Override
    public ArticleDetailVO getArticleDetail(Long id) {
        Article article = getById(id);
        if (article == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if ((article.getStatus() == null || article.getStatus() == 0) && !isCurrentAdmin()) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        baseMapper.incrementViewCount(id);
        // 设备详情包含相关文章的阅读量，阅读计数提交后同步失效两种详情键。
        deviceService.evictDeviceDetailCacheById(article.getRelatedDeviceId());
        int currentViews = article.getViewCount() != null ? article.getViewCount() + 1 : 1;
        article.setViewCount(currentViews);
        ArticleDetailVO vo = toDetailVO(article);
        vo.setPrev(findAdjacentArticle(article, false));
        vo.setNext(findAdjacentArticle(article, true));
        return vo;
    }

    /**
     * 后台管理读取文章详情，用于编辑回填，不递增前台浏览量。
     */
    @Override
    public ArticleDetailVO getAdminArticleDetail(Long id) {
        Article article = getById(id);
        if (article == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        return toDetailVO(article);
    }

    @Override
    public PageVO<ArticleBriefVO> pageAdminArticles(int pageNum, int pageSize, String category, Integer status, String keyword) {
        return pageArticlesInternal(pageNum, pageSize, category, status, keyword, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleDetailVO createArticle(ArticleSaveDTO dto) {
        User current = userService.getCurrentUser();
        if (dto.getRelatedDeviceId() != null && deviceMapper.lockActiveById(dto.getRelatedDeviceId()) == null) {
            throw new ResourceNotFoundException("关联设备", "id", dto.getRelatedDeviceId());
        }
        Article article = new Article();
        applyDto(article, dto);
        article.setAuthorId(current.getId());
        article.setViewCount(0);
        article.setDeleted(0);
        save(article);
        deviceService.evictDeviceDetailCacheById(article.getRelatedDeviceId());
        return toDetailVO(article);
    }

    /**
     * 更新文章全量可编辑字段，使用显式 LambdaUpdateWrapper 确保被清空的摘要、封面和关联设备正确落库为 NULL。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleDetailVO updateArticle(Long id, ArticleSaveDTO dto) {
        Article existing = getById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (dto.getRelatedDeviceId() != null && deviceMapper.lockActiveById(dto.getRelatedDeviceId()) == null) {
            throw new ResourceNotFoundException("关联设备", "id", dto.getRelatedDeviceId());
        }
        Long oldDeviceId = existing.getRelatedDeviceId();
        applyDto(existing, dto);
        update(
                new Article(),
                new LambdaUpdateWrapper<Article>()
                        .eq(Article::getId, id)
                        .set(Article::getTitle, existing.getTitle())
                        .set(Article::getCategory, existing.getCategory())
                        .set(Article::getSummary, existing.getSummary())
                        .set(Article::getCoverImage, existing.getCoverImage())
                        .set(Article::getContent, existing.getContent())
                        .set(Article::getRelatedDeviceId, existing.getRelatedDeviceId())
                        .set(Article::getStatus, existing.getStatus())
        );
        deviceService.evictDeviceDetailCacheById(oldDeviceId);
        if (existing.getRelatedDeviceId() != null && !existing.getRelatedDeviceId().equals(oldDeviceId)) {
            deviceService.evictDeviceDetailCacheById(existing.getRelatedDeviceId());
        }
        return toDetailVO(getById(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteArticle(Long id) {
        Article existing = getById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        removeById(id);
        deviceService.evictDeviceDetailCacheById(existing.getRelatedDeviceId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchDeleteArticles(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        Set<Long> uniqueIds = new LinkedHashSet<>(ids);
        List<Article> existing = listByIds(uniqueIds);
        if (existing.isEmpty()) {
            return 0;
        }
        List<Long> targetIds = existing.stream().map(Article::getId).toList();
        removeByIds(targetIds);
        evictRelatedDeviceCaches(existing);
        return existing.size();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchUpdateArticleStatus(List<Long> ids, Integer status) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        Set<Long> uniqueIds = new LinkedHashSet<>(ids);
        List<Article> existing = listByIds(uniqueIds);
        if (existing.isEmpty()) {
            return 0;
        }
        List<Long> targetIds = existing.stream().map(Article::getId).toList();
        update(
                new Article(),
                new LambdaUpdateWrapper<Article>()
                        .in(Article::getId, targetIds)
                        .set(Article::getStatus, status)
        );
        evictRelatedDeviceCaches(existing);
        return existing.size();
    }

    private void evictRelatedDeviceCaches(List<Article> articles) {
        Set<Long> deviceIds = new LinkedHashSet<>();
        for (Article article : articles) {
            if (article.getRelatedDeviceId() != null) {
                deviceIds.add(article.getRelatedDeviceId());
            }
        }
        for (Long deviceId : deviceIds) {
            deviceService.evictDeviceDetailCacheById(deviceId);
        }
    }

    private PageVO<ArticleBriefVO> pageArticlesInternal(int pageNum, int pageSize, String category, Integer status, String keyword, String orderBy) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        LambdaQueryWrapper<Article> wrapper = new LambdaQueryWrapper<>();
        if (category != null && !category.isBlank()) {
            wrapper.eq(Article::getCategory, category.trim());
        }
        if (status != null) {
            wrapper.eq(Article::getStatus, status);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(q -> q.like(Article::getTitle, kw).or().like(Article::getSummary, kw));
        }
        if ("viewCount".equals(orderBy)) {
            wrapper.orderByDesc(Article::getViewCount).orderByDesc(Article::getCreatedAt).orderByDesc(Article::getId);
        } else {
            wrapper.orderByDesc(Article::getCreatedAt).orderByDesc(Article::getId);
        }
        Page<Article> page = page(new Page<>(safePage, safeSize), wrapper);
        List<ArticleBriefVO> records = page.getRecords().stream().map(this::toBriefVO).toList();
        return PageVO.of(page, records);
    }

    private ArticleAdjacentVO findAdjacentArticle(Article current, boolean isNext) {
        if (current == null || current.getStatus() == null || current.getStatus() != 1
                || current.getCreatedAt() == null || current.getId() == null) {
            return null;
        }
        LambdaQueryWrapper<Article> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(Article::getId, Article::getTitle)
                .eq(Article::getStatus, 1);
        if (isNext) {
            wrapper.and(q -> q.gt(Article::getCreatedAt, current.getCreatedAt())
                            .or(same -> same.eq(Article::getCreatedAt, current.getCreatedAt())
                                    .gt(Article::getId, current.getId())))
                    .orderByAsc(Article::getCreatedAt)
                    .orderByAsc(Article::getId);
        } else {
            wrapper.and(q -> q.lt(Article::getCreatedAt, current.getCreatedAt())
                            .or(same -> same.eq(Article::getCreatedAt, current.getCreatedAt())
                                    .lt(Article::getId, current.getId())))
                    .orderByDesc(Article::getCreatedAt)
                    .orderByDesc(Article::getId);
        }
        Page<Article> page = page(new Page<>(1, 1, false), wrapper);
        if (page.getRecords().isEmpty()) {
            return null;
        }
        Article target = page.getRecords().get(0);
        return new ArticleAdjacentVO(target.getId(), target.getTitle());
    }

    private void applyDto(Article article, ArticleSaveDTO dto) {
        article.setTitle(dto.getTitle().trim());
        article.setCategory(dto.getCategory().trim());
        article.setSummary(dto.getSummary() != null ? dto.getSummary().trim() : null);
        article.setCoverImage(dto.getCoverImage() != null && !dto.getCoverImage().isBlank()
                ? dto.getCoverImage().trim() : null);
        article.setContent(dto.getContent());
        article.setRelatedDeviceId(dto.getRelatedDeviceId());
        article.setStatus(dto.getStatus() != null ? dto.getStatus() : 1);
    }

    private ArticleBriefVO toBriefVO(Article article) {
        return new ArticleBriefVO(
                article.getId(),
                article.getTitle(),
                article.getCategory(),
                article.getSummary(),
                StorageUrlNormalizer.normalize(article.getCoverImage()),
                article.getRelatedDeviceId(),
                article.getAuthorId(),
                article.getViewCount(),
                article.getStatus(),
                article.getCreatedAt()
        );
    }

    private ArticleDetailVO toDetailVO(Article article) {
        ArticleDetailVO vo = new ArticleDetailVO();
        vo.setId(article.getId());
        vo.setTitle(article.getTitle());
        vo.setCategory(article.getCategory());
        vo.setSummary(article.getSummary());
        vo.setCoverImage(StorageUrlNormalizer.normalize(article.getCoverImage()));
        vo.setRelatedDeviceId(article.getRelatedDeviceId());
        vo.setAuthorId(article.getAuthorId());
        vo.setViewCount(article.getViewCount());
        vo.setStatus(article.getStatus());
        vo.setCreatedAt(article.getCreatedAt());
        vo.setContent(article.getContent());
        vo.setUpdatedAt(article.getUpdatedAt());
        if (article.getRelatedDeviceId() != null) {
            Device device = deviceMapper.selectById(article.getRelatedDeviceId());
            if (device != null) {
                DeviceBriefVO brief = deviceService.toBriefVO(device);
                vo.setRelatedDevice(brief);
            }
        }
        return vo;
    }

    private boolean isCurrentAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return false;
        }
        return auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
    }

}
