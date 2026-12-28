package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.dto.ArticleReviewDTO;
import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.dto.CreatorArticleSaveDTO;
import com.example.backend.entity.Article;
import com.example.backend.entity.Device;
import com.example.backend.entity.User;
import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.UserMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.ArticleService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.ArticleAdjacentVO;
import com.example.backend.vo.ArticleBriefVO;
import com.example.backend.vo.ArticleDetailVO;
import com.example.backend.vo.ArticleReviewLogVO;
import com.example.backend.vo.CreatorStatsVO;
import com.example.backend.vo.DeviceBriefVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 评测资讯业务实现，覆盖前台阅读、创作者投稿流转、管理员审核留痕与后台全量管理。
 */
@Service
@RequiredArgsConstructor
public class ArticleServiceImpl extends ServiceImpl<ArticleMapper, Article> implements ArticleService {

    private final DeviceMapper deviceMapper;
    private final DeviceService deviceService;
    private final UserService userService;
    private final UserMapper userMapper;
    private final AiKnowledgeService knowledgeService;
    private final RedisUtils redisUtils;

    // 只在文章变更提交后让旧索引失效，避免回滚污染检索结果或在写事务中调用向量服务。
    private void invalidateKnowledge() {
        knowledgeService.advanceContentVersion();
        redisUtils.afterCommit(knowledgeService::invalidateIndex);
    }

    @Override
    public PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword) {
        return pagePublicArticles(pageNum, pageSize, category, keyword, null);
    }

    @Override
    public PageVO<ArticleBriefVO> pagePublicArticles(int pageNum, int pageSize, String category, String keyword, String orderBy) {
        return pageArticlesInternal(pageNum, pageSize, category, Article.STATUS_PUBLISHED, keyword, orderBy, null);
    }

    /**
     * 获取前台文章详情并递增浏览量；未公开发布的稿件（草稿/待审/已退回）仅管理员可见。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleDetailVO getArticleDetail(Long id) {
        Article article = getById(id);
        if (article == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (!Integer.valueOf(Article.STATUS_PUBLISHED).equals(article.getStatus()) && !isCurrentAdmin()) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        // 文章可能在查询后被删除，计数更新未命中时停止返回旧内容。
        if (baseMapper.incrementViewCount(id) == 0) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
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
     * 后台管理读取文章详情，用于编辑回填或审校预览，不递增前台浏览量。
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
        String orderBy = Integer.valueOf(Article.STATUS_PENDING).equals(status) ? "submittedAt" : null;
        return pageArticlesInternal(pageNum, pageSize, category, status, keyword, orderBy, null);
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
        article.setCreatorManaged(false);
        article.setAuthorId(current.getId());
        article.setViewCount(0);
        article.setDeleted(0);
        save(article);
        invalidateKnowledge();
        deviceService.evictDeviceDetailCacheById(article.getRelatedDeviceId());
        return toDetailVO(article);
    }

    /**
     * 更新文章全量可编辑字段，使用显式 LambdaUpdateWrapper 确保被清空的摘要、封面和关联设备正确落库为 NULL。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleDetailVO updateArticle(Long id, ArticleSaveDTO dto) {
        if (dto.getRelatedDeviceId() != null && deviceMapper.lockActiveById(dto.getRelatedDeviceId()) == null) {
            throw new ResourceNotFoundException("关联设备", "id", dto.getRelatedDeviceId());
        }
        Article existing = baseMapper.lockActiveById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (existing.requiresReview()) {
            throw new BusinessException(409, "投稿须由作者在创作中心修改，发布请走审核中心");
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
        invalidateKnowledge();
        // 更换关联设备后，新旧两台设备的相关文章列表都需要刷新。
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
        invalidateKnowledge();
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
        invalidateKnowledge();
        evictRelatedDeviceCaches(existing);
        return existing.size();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchUpdateArticleStatus(List<Long> ids, Integer status) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        if (!Objects.equals(status, Article.STATUS_DRAFT) && !Objects.equals(status, Article.STATUS_PUBLISHED)) {
            throw new BusinessException(400, "仅支持上架或下架");
        }
        // 单条上下架也走此入口。整批按主键锁定并校验，混选失效记录时不做部分更新。
        Set<Long> uniqueIds = new LinkedHashSet<>(ids);
        List<Article> existing = list(new LambdaQueryWrapper<Article>()
                .in(Article::getId, uniqueIds).orderByAsc(Article::getId).last("FOR UPDATE"));
        if (existing.size() != uniqueIds.size()) {
            throw new BusinessException(409, "部分文章已不存在，请刷新列表");
        }
        for (Article article : existing) {
            boolean takingDown = status == Article.STATUS_DRAFT && Objects.equals(article.getStatus(), Article.STATUS_PUBLISHED);
            if (article.requiresReview() && !takingDown) {
                throw new BusinessException(409, "投稿只能在此下架，重新发布须由作者送审");
            }
        }
        List<Long> targetIds = existing.stream().map(Article::getId).toList();
        update(
                new Article(),
                new LambdaUpdateWrapper<Article>()
                        .in(Article::getId, targetIds)
                        .set(Article::getStatus, status)
        );
        invalidateKnowledge();
        evictRelatedDeviceCaches(existing);
        return existing.size();
    }

    // =========================================================================
    // 创作中心业务（面向全站登录创作者：普通用户 / 认证测评人 / 管理员）
    // =========================================================================

    @Override
    public CreatorStatsVO getCreatorStats() {
        User current = userService.getCurrentUser();
        List<Article> mine = list(new LambdaQueryWrapper<Article>()
                .select(Article::getStatus, Article::getViewCount)
                .eq(Article::getAuthorId, current.getId()));
        long draft = 0;
        long pending = 0;
        long rejected = 0;
        long published = 0;
        long views = 0;
        for (Article item : mine) {
            int st = item.getStatus() == null ? Article.STATUS_DRAFT : item.getStatus();
            switch (st) {
                case Article.STATUS_PUBLISHED -> published++;
                case Article.STATUS_PENDING -> pending++;
                case Article.STATUS_REJECTED -> rejected++;
                default -> draft++;
            }
            if (item.getViewCount() != null) {
                views += item.getViewCount();
            }
        }
        String role = resolveUserRole(current.getId());
        String nickname = (current.getNickname() != null && !current.getNickname().isBlank())
                ? current.getNickname() : current.getUsername();
        return new CreatorStatsVO(mine.size(), draft, pending, rejected, published, views, role, nickname);
    }

    @Override
    public PageVO<ArticleBriefVO> pageCreatorArticles(int pageNum, int pageSize, String category, Integer status, String keyword) {
        User current = userService.getCurrentUser();
        return pageArticlesInternal(pageNum, pageSize, category, status, keyword, "updatedAt", current.getId());
    }

    @Override
    public ArticleDetailVO getCreatorArticleDetail(Long id) {
        User current = userService.getCurrentUser();
        Article article = getById(id);
        if (article == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (!current.getId().equals(article.getAuthorId())) {
            throw new BusinessException(403, "无权查看他人稿件");
        }
        return toDetailVO(article);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleDetailVO createCreatorArticle(CreatorArticleSaveDTO dto) {
        User current = userService.getCurrentUser();
        if (dto.getRelatedDeviceId() != null && deviceMapper.lockActiveById(dto.getRelatedDeviceId()) == null) {
            throw new ResourceNotFoundException("关联设备", "id", dto.getRelatedDeviceId());
        }
        boolean submitNow = Boolean.TRUE.equals(dto.getSubmit());
        Article article = new Article();
        applyCreatorDto(article, dto);
        article.setCreatorManaged(true);
        article.setAuthorId(current.getId());
        article.setViewCount(0);
        article.setDeleted(0);
        article.setStatus(submitNow ? Article.STATUS_PENDING : Article.STATUS_DRAFT);
        article.setSubmissionVersion(submitNow ? 1L : 0L);
        article.setSubmittedAt(submitNow ? LocalDateTime.now() : null);
        article.setReviewReason(null);
        save(article);
        return toDetailVO(getById(article.getId()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ArticleDetailVO updateCreatorArticle(Long id, CreatorArticleSaveDTO dto) {
        User current = userService.getCurrentUser();
        // 统一先锁关联设备再锁稿件行，避免与审核线程交叉加锁导致死锁。
        if (dto.getRelatedDeviceId() != null && deviceMapper.lockActiveById(dto.getRelatedDeviceId()) == null) {
            throw new ResourceNotFoundException("关联设备", "id", dto.getRelatedDeviceId());
        }
        Article existing = baseMapper.lockActiveById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (!current.getId().equals(existing.getAuthorId())) {
            throw new BusinessException(403, "无权编辑他人稿件");
        }
        int currentStatus = existing.getStatus() == null ? Article.STATUS_DRAFT : existing.getStatus();
        if (currentStatus == Article.STATUS_PUBLISHED) {
            throw new BusinessException(409, "已发布稿件不可直接编辑，请先下架退回草稿后再修改重提");
        }
        if (currentStatus == Article.STATUS_PENDING) {
            throw new BusinessException(409, "审核中稿件不可直接编辑，请先撤回至草稿箱");
        }

        boolean submitNow = Boolean.TRUE.equals(dto.getSubmit());
        applyCreatorDto(existing, dto);
        LambdaUpdateWrapper<Article> wrapper = new LambdaUpdateWrapper<Article>()
                .eq(Article::getId, id)
                .set(Article::getCreatorManaged, true)
                .set(Article::getTitle, existing.getTitle())
                .set(Article::getCategory, existing.getCategory())
                .set(Article::getSummary, existing.getSummary())
                .set(Article::getCoverImage, existing.getCoverImage())
                .set(Article::getContent, existing.getContent())
                .set(Article::getRelatedDeviceId, existing.getRelatedDeviceId());
        if (submitNow) {
            wrapper.set(Article::getStatus, Article.STATUS_PENDING)
                    .setSql("submission_version = submission_version + 1")
                    .set(Article::getSubmittedAt, LocalDateTime.now())
                    .set(Article::getReviewReason, null);
        } else {
            // 退回稿件暂存为草稿时保留上次退回意见，便于创作者继续对照修改直至重新送审。
            wrapper.set(Article::getStatus, Article.STATUS_DRAFT);
        }
        update(new Article(), wrapper);
        return toDetailVO(getById(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void submitCreatorArticle(Long id) {
        User current = userService.getCurrentUser();
        Article snapshot = getById(id);
        if (snapshot == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (!current.getId().equals(snapshot.getAuthorId())) {
            throw new BusinessException(403, "无权提交他人稿件");
        }
        Article existing = lockSubmission(snapshot);
        int st = existing.getStatus() == null ? Article.STATUS_DRAFT : existing.getStatus();
        if (st != Article.STATUS_DRAFT && st != Article.STATUS_REJECTED) {
            throw new BusinessException(409, "当前稿件状态不可提交审核");
        }
        update(new Article(), new LambdaUpdateWrapper<Article>()
                .eq(Article::getId, id)
                .set(Article::getCreatorManaged, true)
                .set(Article::getStatus, Article.STATUS_PENDING)
                .setSql("submission_version = submission_version + 1")
                .set(Article::getSubmittedAt, LocalDateTime.now())
                .set(Article::getReviewReason, null));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void withdrawCreatorArticle(Long id) {
        User current = userService.getCurrentUser();
        Article existing = baseMapper.lockActiveById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (!current.getId().equals(existing.getAuthorId())) {
            throw new BusinessException(403, "无权撤回他人稿件");
        }
        if (!Integer.valueOf(Article.STATUS_PENDING).equals(existing.getStatus())) {
            throw new BusinessException(409, "稿件已被审核或不在待审核状态，无法撤回");
        }
        update(new Article(), new LambdaUpdateWrapper<Article>()
                .eq(Article::getId, id)
                .set(Article::getStatus, Article.STATUS_DRAFT));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unpublishCreatorArticle(Long id) {
        User current = userService.getCurrentUser();
        Article existing = baseMapper.lockActiveById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (!current.getId().equals(existing.getAuthorId())) {
            throw new BusinessException(403, "无权下架他人稿件");
        }
        if (!Integer.valueOf(Article.STATUS_PUBLISHED).equals(existing.getStatus())) {
            throw new BusinessException(409, "仅已发布稿件可执行下架重编");
        }
        update(new Article(), new LambdaUpdateWrapper<Article>()
                .eq(Article::getId, id)
                .set(Article::getCreatorManaged, true)
                .set(Article::getStatus, Article.STATUS_DRAFT));
        // 下架公开文章后，须在事务提交后刷新关联设备详情缓存和 AI 知识库索引。
        invalidateKnowledge();
        deviceService.evictDeviceDetailCacheById(existing.getRelatedDeviceId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCreatorArticle(Long id) {
        User current = userService.getCurrentUser();
        Article existing = baseMapper.lockActiveById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (!current.getId().equals(existing.getAuthorId())) {
            throw new BusinessException(403, "无权删除他人稿件");
        }
        int st = existing.getStatus() == null ? Article.STATUS_DRAFT : existing.getStatus();
        if (st == Article.STATUS_PENDING) {
            throw new BusinessException(409, "审核中稿件请先撤回至草稿箱后再删除");
        }
        if (st == Article.STATUS_PUBLISHED) {
            throw new BusinessException(409, "已发布稿件请先下架退回草稿后再删除");
        }
        removeById(id);
    }

    // =========================================================================
    // 管理员审校与审核审计日志
    // =========================================================================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reviewArticle(Long id, ArticleReviewDTO dto) {
        Long operatorId = userService.getCurrentUser().getId();
        boolean approved = Boolean.TRUE.equals(dto.getApproved());
        String reason = dto.getReason() == null ? "" : dto.getReason().strip();
        if (!approved && reason.isBlank()) {
            throw new BusinessException(400, "退回稿件时请填写修改意见");
        }

        Article snapshot = getById(id);
        if (snapshot == null) {
            throw new ResourceNotFoundException("文章", "id", id);
        }
        if (operatorId.equals(snapshot.getAuthorId())) {
            throw new BusinessException(400, "不能审核本人提交的稿件");
        }
        Article locked = approved ? lockSubmission(snapshot) : baseMapper.lockActiveById(id);
        if (locked == null || !Integer.valueOf(Article.STATUS_PENDING).equals(locked.getStatus())
                || !Objects.equals(snapshot.getSubmittedAt(), locked.getSubmittedAt())
                || !Objects.equals(snapshot.getAuthorId(), locked.getAuthorId())) {
            throw new BusinessException(409, "稿件已被处理或已被作者撤回");
        }

        // 以管理员实际预览的送审轮次为准，同一秒内撤回再提交也必须重新审阅。
        if (!Objects.equals(locked.getSubmissionVersion(), dto.getSubmissionVersion())) {
            throw new BusinessException(409, "稿件已重新送审，请重新打开并审阅最新内容");
        }
        int targetStatus = approved ? Article.STATUS_PUBLISHED : Article.STATUS_REJECTED;
        String storedReason = reason.isBlank() ? null : reason;
        LocalDateTime now = LocalDateTime.now();
        boolean updated = update(new Article(), new LambdaUpdateWrapper<Article>()
                .eq(Article::getId, id)
                .eq(Article::getStatus, Article.STATUS_PENDING)
                .eq(Article::getSubmissionVersion, dto.getSubmissionVersion())
                .set(Article::getStatus, targetStatus)
                .set(Article::getReviewReason, storedReason)
                .set(Article::getReviewedBy, operatorId)
                .set(Article::getReviewedAt, now));
        if (!updated) {
            throw new BusinessException(409, "稿件状态已变更，请刷新审核队列");
        }
        String action = approved ? "APPROVE" : "REJECT";
        if (baseMapper.insertReviewLog(operatorId, id, action, reason) != 1) {
            throw new BusinessException(500, "审核日志保存失败");
        }
        if (approved) {
            invalidateKnowledge();
            deviceService.evictDeviceDetailCacheById(locked.getRelatedDeviceId());
        }
    }

    // 送审、通过与设备删除统一先锁设备再锁文章。关联改变时回滚，不能持有文章锁再追锁另一台设备。
    private Article lockSubmission(Article snapshot) {
        Long deviceId = snapshot.getRelatedDeviceId();
        if (deviceId != null && deviceMapper.lockActiveById(deviceId) == null) {
            throw new BusinessException(409, "关联设备已下架，请刷新稿件并由作者更换或清空关联设备");
        }
        Article locked = baseMapper.lockActiveById(snapshot.getId());
        if (locked == null || !Objects.equals(snapshot.getAuthorId(), locked.getAuthorId())
                || !Objects.equals(deviceId, locked.getRelatedDeviceId())
                || !Objects.equals(snapshot.getStatus(), locked.getStatus())) {
            throw new BusinessException(409, "稿件状态或关联设备已变化，请刷新后重试");
        }
        return locked;
    }

    @Override
    public PageVO<ArticleReviewLogVO> pageArticleReviewLogs(int pageNum, int pageSize) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        Page<ArticleReviewLogVO> page = baseMapper.selectReviewLogs(new Page<>(safePage, safeSize));
        return PageVO.of(page, page.getRecords());
    }

    // =========================================================================
    // 内部组装与批量元数据回填（避免分页 N+1 查询）
    // =========================================================================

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

    private PageVO<ArticleBriefVO> pageArticlesInternal(int pageNum, int pageSize, String category,
                                                        Integer status, String keyword, String orderBy,
                                                        Long authorId) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        LambdaQueryWrapper<Article> wrapper = new LambdaQueryWrapper<>();
        if (authorId != null) {
            wrapper.eq(Article::getAuthorId, authorId);
        }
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
        } else if ("updatedAt".equals(orderBy)) {
            wrapper.orderByDesc(Article::getUpdatedAt).orderByDesc(Article::getId);
        } else if ("submittedAt".equals(orderBy)) {
            wrapper.orderByAsc(Article::getSubmittedAt).orderByAsc(Article::getId);
        } else {
            wrapper.orderByDesc(Article::getCreatedAt).orderByDesc(Article::getId);
        }
        Page<Article> page = page(new Page<>(safePage, safeSize), wrapper);
        List<ArticleBriefVO> records = toBriefVOList(page.getRecords());
        return PageVO.of(page, records);
    }

    /** 批量组装作者昵称、角色与关联机型名称，避免列表逐行查库。 */
    private List<ArticleBriefVO> toBriefVOList(List<Article> articles) {
        if (articles == null || articles.isEmpty()) {
            return List.of();
        }
        Set<Long> authorIds = new LinkedHashSet<>();
        Set<Long> deviceIds = new LinkedHashSet<>();
        for (Article article : articles) {
            if (article.getAuthorId() != null) {
                authorIds.add(article.getAuthorId());
            }
            if (article.getRelatedDeviceId() != null) {
                deviceIds.add(article.getRelatedDeviceId());
            }
        }
        Map<Long, String> authorNicknames = new HashMap<>();
        Map<Long, String> authorRoles = new HashMap<>();
        if (!authorIds.isEmpty()) {
            List<Long> idList = List.copyOf(authorIds);
            for (User user : userMapper.selectByIds(idList)) {
                String label = (user.getNickname() != null && !user.getNickname().isBlank())
                        ? user.getNickname() : user.getUsername();
                authorNicknames.put(user.getId(), label);
            }
            Set<Long> adminIds = new HashSet<>(userMapper.findAdminIds(idList));
            Set<Long> reviewerIds = new HashSet<>(userMapper.findUserIdsByRoleCode("ROLE_REVIEWER", idList));
            for (Long uid : idList) {
                String role = adminIds.contains(uid)
                        ? "ADMIN"
                        : (reviewerIds.contains(uid) ? "REVIEWER" : "USER");
                authorRoles.put(uid, role);
            }
        }
        Map<Long, String> deviceNames = new HashMap<>();
        if (!deviceIds.isEmpty()) {
            for (Device device : deviceMapper.selectByIds(List.copyOf(deviceIds))) {
                deviceNames.put(device.getId(), device.getName());
            }
        }
        return articles.stream().map(article -> {
            ArticleBriefVO vo = toBriefVO(article);
            if (article.getAuthorId() != null) {
                vo.setAuthorNickname(authorNicknames.getOrDefault(article.getAuthorId(), "站内创作者"));
                vo.setAuthorRole(authorRoles.getOrDefault(article.getAuthorId(), "USER"));
            }
            if (article.getRelatedDeviceId() != null) {
                vo.setRelatedDeviceName(deviceNames.get(article.getRelatedDeviceId()));
            }
            return vo;
        }).toList();
    }

    /** 按创建时间和主键共同定位相邻文章，同一时刻创建的文章也能逐篇访问。 */
    private ArticleAdjacentVO findAdjacentArticle(Article current, boolean isNext) {
        if (current == null || !Integer.valueOf(Article.STATUS_PUBLISHED).equals(current.getStatus())
                || current.getCreatedAt() == null || current.getId() == null) {
            return null;
        }
        LambdaQueryWrapper<Article> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(Article::getId, Article::getTitle)
                .eq(Article::getStatus, Article.STATUS_PUBLISHED);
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
        article.setSummary(dto.getSummary() != null && !dto.getSummary().isBlank() ? dto.getSummary().trim() : null);
        article.setCoverImage(dto.getCoverImage() != null && !dto.getCoverImage().isBlank()
                ? dto.getCoverImage().trim() : null);
        article.setContent(dto.getContent());
        article.setRelatedDeviceId(dto.getRelatedDeviceId());
        article.setStatus(dto.getStatus());
    }

    private void applyCreatorDto(Article article, CreatorArticleSaveDTO dto) {
        article.setTitle(dto.getTitle().trim());
        article.setCategory(dto.getCategory().trim());
        article.setSummary(dto.getSummary() != null && !dto.getSummary().isBlank() ? dto.getSummary().trim() : null);
        article.setCoverImage(dto.getCoverImage() != null && !dto.getCoverImage().isBlank()
                ? dto.getCoverImage().trim() : null);
        article.setContent(dto.getContent());
        article.setRelatedDeviceId(dto.getRelatedDeviceId());
    }

    private ArticleBriefVO toBriefVO(Article article) {
        ArticleBriefVO vo = new ArticleBriefVO(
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
        vo.setCreatorManaged(article.requiresReview());
        vo.setReviewReason(article.getReviewReason());
        vo.setSubmittedAt(article.getSubmittedAt());
        vo.setReviewedBy(article.getReviewedBy());
        vo.setReviewedAt(article.getReviewedAt());
        vo.setUpdatedAt(article.getUpdatedAt());
        return vo;
    }

    private ArticleDetailVO toDetailVO(Article article) {
        ArticleDetailVO vo = new ArticleDetailVO();
        vo.setSubmissionVersion(article.getSubmissionVersion());
        vo.setId(article.getId());
        vo.setTitle(article.getTitle());
        vo.setCategory(article.getCategory());
        vo.setSummary(article.getSummary());
        vo.setCoverImage(StorageUrlNormalizer.normalize(article.getCoverImage()));
        vo.setRelatedDeviceId(article.getRelatedDeviceId());
        vo.setAuthorId(article.getAuthorId());
        vo.setViewCount(article.getViewCount());
        vo.setStatus(article.getStatus());
        vo.setCreatorManaged(article.requiresReview());
        vo.setReviewReason(article.getReviewReason());
        vo.setSubmittedAt(article.getSubmittedAt());
        vo.setReviewedBy(article.getReviewedBy());
        vo.setReviewedAt(article.getReviewedAt());
        vo.setCreatedAt(article.getCreatedAt());
        vo.setUpdatedAt(article.getUpdatedAt());
        vo.setContent(article.getContent());
        if (article.getAuthorId() != null) {
            User author = userMapper.selectById(article.getAuthorId());
            if (author != null) {
                String label = (author.getNickname() != null && !author.getNickname().isBlank())
                        ? author.getNickname() : author.getUsername();
                vo.setAuthorNickname(label);
            } else {
                vo.setAuthorNickname("站内创作者");
            }
            vo.setAuthorRole(resolveUserRole(article.getAuthorId()));
        }
        if (article.getRelatedDeviceId() != null) {
            Device device = deviceMapper.selectById(article.getRelatedDeviceId());
            if (device != null) {
                DeviceBriefVO brief = deviceService.toBriefVO(device);
                vo.setRelatedDevice(brief);
                vo.setRelatedDeviceName(device.getName());
            }
        }
        return vo;
    }

    private String resolveUserRole(Long userId) {
        if (userId == null) {
            return "USER";
        }
        List<String> codes = userMapper.findRoleCodesByUserId(userId);
        if (codes != null) {
            if (codes.contains("ROLE_ADMIN")) {
                return "ADMIN";
            }
            if (codes.contains("ROLE_REVIEWER")) {
                return "REVIEWER";
            }
        }
        return "USER";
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
