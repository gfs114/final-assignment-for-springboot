package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminKnowledgeDocQueryDTO;
import com.example.backend.dto.AdminKnowledgeDocSaveDTO;
import com.example.backend.dto.AdminKnowledgeSearchDTO;
import com.example.backend.entity.AiKnowledgeDoc;
import com.example.backend.entity.Article;
import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.AiKnowledgeDocMapper;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.service.AdminKnowledgeService;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.UserService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.AdminKnowledgeDocVO;
import com.example.backend.vo.AdminKnowledgeSearchVO;
import com.example.backend.vo.AdminKnowledgeSummaryVO;
import com.example.backend.vo.AiRagRebuildVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * 后台知识库管理实现：所有写操作均在数据库事务内落库并写入 admin_action_logs 审计表，
 * 事务提交后通过 afterCommit 异步失效 RAG 索引代次，保证回滚不污染检索且变更即时可见。
 */
@Service
@RequiredArgsConstructor
public class AdminKnowledgeServiceImpl implements AdminKnowledgeService {

    private static final long MAX_IMPORT_BYTES = 512L * 1024L;
    private static final int MAX_CONTENT_CHARS = 60_000;

    private final AiKnowledgeDocMapper knowledgeDocMapper;
    private final ArticleMapper articleMapper;
    private final AiKnowledgeService knowledgeService;
    private final AiProviderService aiProviderService;
    private final UserService userService;
    private final RedisUtils redisUtils;

    @Override
    public AdminKnowledgeSummaryVO getSummary() {
        long totalDocs = knowledgeDocMapper.selectCount(new LambdaQueryWrapper<>());
        long enabledDocs = knowledgeDocMapper.selectCount(new LambdaQueryWrapper<AiKnowledgeDoc>()
                .eq(AiKnowledgeDoc::getEnabled, 1));
        long disabledDocs = Math.max(0L, totalDocs - enabledDocs);
        long publishedArticles = articleMapper.selectCount(new LambdaQueryWrapper<Article>()
                .eq(Article::getStatus, Article.STATUS_PUBLISHED));
        String activeProvider = aiProviderService.getActiveProvider();
        AiKnowledgeService.KnowledgeStatus status = knowledgeService.getStatusSnapshot(activeProvider);
        List<AdminKnowledgeSummaryVO.CategoryCount> categories = knowledgeDocMapper.selectCategoryCounts();

        return new AdminKnowledgeSummaryVO(
                totalDocs,
                enabledDocs,
                disabledDocs,
                publishedArticles,
                status.documentCount(),
                status.ragMode(),
                activeProvider,
                status.initialized(),
                status.updatedAt(),
                categories == null ? List.of() : categories
        );
    }

    @Override
    public PageVO<AdminKnowledgeDocVO> pageDocs(AdminKnowledgeDocQueryDTO query) {
        String category = cleanOptionalCategory(query.getCategory());
        Integer enabled = query.getEnabled() == null ? null : (Boolean.TRUE.equals(query.getEnabled()) ? 1 : 0);
        String keyword = clean(query.getKeyword());

        Page<AdminKnowledgeDocVO> page = new Page<>(query.getPageNum(), query.getPageSize());
        Page<AdminKnowledgeDocVO> result = knowledgeDocMapper.selectAdminDocPage(page, category, enabled, keyword);
        List<AdminKnowledgeDocVO> records = result.getRecords();
        if (records != null) {
            for (AdminKnowledgeDocVO vo : records) {
                vo.setChunkCount(AiKnowledgeServiceImpl.estimateKnowledgeChunkCount(vo.getContent()));
            }
        }
        return PageVO.of(result, records);
    }

    @Override
    public AdminKnowledgeDocVO getDocDetail(Long id) {
        AdminKnowledgeDocVO vo = knowledgeDocMapper.selectAdminDocById(id);
        if (vo == null) {
            throw new ResourceNotFoundException("知识文档", "id", id);
        }
        vo.setChunkCount(AiKnowledgeServiceImpl.estimateKnowledgeChunkCount(vo.getContent()));
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AdminKnowledgeDocVO createDoc(AdminKnowledgeDocSaveDTO dto) {
        Long operatorId = userService.getCurrentUser().getId();
        AiKnowledgeDoc doc = new AiKnowledgeDoc();
        doc.setTitle(dto.getTitle().trim());
        doc.setCategory(normalizeRequiredCategory(dto.getCategory()));
        doc.setTags(normalizeTags(dto.getTags()));
        doc.setSourceFilename("");
        doc.setContent(dto.getContent().trim());
        doc.setEnabled(Boolean.FALSE.equals(dto.getEnabled()) ? 0 : 1);
        doc.setCreatedBy(operatorId);
        doc.setUpdatedBy(operatorId);
        knowledgeDocMapper.insert(doc);

        String auditReason = "新增知识文档「" + doc.getTitle() + "」，分类="
                + AiKnowledgeDoc.categoryLabel(doc.getCategory())
                + "，状态=" + (doc.getEnabled() == 1 ? "启用" : "停用");
        knowledgeDocMapper.insertKnowledgeAuditLog(operatorId, doc.getId(), "CREATE_KNOWLEDGE_DOC", auditReason);
        invalidateKnowledgeAfterCommit();
        return getDocDetail(doc.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AdminKnowledgeDocVO updateDoc(Long id, AdminKnowledgeDocSaveDTO dto) {
        AiKnowledgeDoc existing = knowledgeDocMapper.selectById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("知识文档", "id", id);
        }
        Long operatorId = userService.getCurrentUser().getId();
        existing.setTitle(dto.getTitle().trim());
        existing.setCategory(normalizeRequiredCategory(dto.getCategory()));
        existing.setTags(normalizeTags(dto.getTags()));
        existing.setContent(dto.getContent().trim());
        existing.setEnabled(Boolean.FALSE.equals(dto.getEnabled()) ? 0 : 1);
        existing.setUpdatedBy(operatorId);
        knowledgeDocMapper.updateById(existing);

        String auditReason = "更新知识文档「" + existing.getTitle() + "」，分类="
                + AiKnowledgeDoc.categoryLabel(existing.getCategory())
                + "，字数=" + existing.getContent().length();
        knowledgeDocMapper.insertKnowledgeAuditLog(operatorId, existing.getId(), "UPDATE_KNOWLEDGE_DOC", auditReason);
        invalidateKnowledgeAfterCommit();
        return getDocDetail(existing.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AdminKnowledgeDocVO importDoc(MultipartFile file, String category, String title, String tags, Boolean enabled) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要导入的 Markdown 或纯文本文件");
        }
        if (file.getSize() > MAX_IMPORT_BYTES) {
            throw new BusinessException(400, "单次导入文件大小不能超过 512 KB");
        }
        String originalFilename = file.getOriginalFilename() == null ? "imported.txt" : file.getOriginalFilename().trim();
        String cleanFilename = stripPathPrefix(originalFilename);
        String lower = cleanFilename.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".md") && !lower.endsWith(".markdown") && !lower.endsWith(".txt")) {
            throw new BusinessException(400, "仅支持导入 .md、.markdown 或 .txt 文本文件");
        }
        String rawText;
        try {
            byte[] bytes = file.getBytes();
            rawText = new String(bytes, StandardCharsets.UTF_8);
            // 去除 UTF-8 BOM，避免首行标题或 Markdown 标记匹配异常。
            if (rawText.startsWith("\uFEFF")) {
                rawText = rawText.substring(1);
            }
            rawText = rawText.trim();
        } catch (IOException ex) {
            throw new BusinessException(400, "读取上传文件失败，请确认文件为 UTF-8 编码文本");
        }
        if (rawText.isEmpty()) {
            throw new BusinessException(400, "导入的文件内容为空");
        }
        if (rawText.length() > MAX_CONTENT_CHARS) {
            throw new BusinessException(400, "导入文件内容超过 60000 字上限，请拆分后导入");
        }

        String resolvedTitle = resolveImportedTitle(title, cleanFilename, rawText);
        String resolvedCategory = normalizeRequiredCategory(
                (category == null || category.isBlank()) ? AiKnowledgeDoc.CATEGORY_CUSTOM : category
        );
        Long operatorId = userService.getCurrentUser().getId();

        AiKnowledgeDoc doc = new AiKnowledgeDoc();
        doc.setTitle(resolvedTitle);
        doc.setCategory(resolvedCategory);
        doc.setTags(normalizeTags(tags));
        doc.setSourceFilename(truncate(cleanFilename, 200));
        doc.setContent(rawText);
        doc.setEnabled(Boolean.FALSE.equals(enabled) ? 0 : 1);
        doc.setCreatedBy(operatorId);
        doc.setUpdatedBy(operatorId);
        knowledgeDocMapper.insert(doc);

        String auditReason = "导入知识文件「" + doc.getSourceFilename() + "」为「" + doc.getTitle()
                + "」，字数=" + rawText.length();
        knowledgeDocMapper.insertKnowledgeAuditLog(operatorId, doc.getId(), "IMPORT_KNOWLEDGE_DOC", auditReason);
        invalidateKnowledgeAfterCommit();
        return getDocDetail(doc.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AdminKnowledgeDocVO toggleEnabled(Long id, boolean enabled) {
        AiKnowledgeDoc existing = knowledgeDocMapper.selectById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("知识文档", "id", id);
        }
        Long operatorId = userService.getCurrentUser().getId();
        existing.setEnabled(enabled ? 1 : 0);
        existing.setUpdatedBy(operatorId);
        knowledgeDocMapper.updateById(existing);

        String auditReason = (enabled ? "启用" : "停用") + "知识文档「" + existing.getTitle() + "」参与 RAG 检索";
        knowledgeDocMapper.insertKnowledgeAuditLog(operatorId, existing.getId(), "TOGGLE_KNOWLEDGE_DOC", auditReason);
        invalidateKnowledgeAfterCommit();
        return getDocDetail(existing.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDoc(Long id) {
        AiKnowledgeDoc existing = knowledgeDocMapper.selectById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("知识文档", "id", id);
        }
        Long operatorId = userService.getCurrentUser().getId();
        knowledgeDocMapper.deleteById(id);
        String auditReason = "删除知识文档「" + existing.getTitle() + "」";
        knowledgeDocMapper.insertKnowledgeAuditLog(operatorId, existing.getId(), "DELETE_KNOWLEDGE_DOC", auditReason);
        invalidateKnowledgeAfterCommit();
    }

    @Override
    public AdminKnowledgeSearchVO testSearch(AdminKnowledgeSearchDTO dto) {
        String activeProvider = aiProviderService.getActiveProvider();
        int topK = dto.getTopK() == null ? 5 : dto.getTopK();
        return knowledgeService.debugSearch(dto.getQuery().trim(), topK, activeProvider);
    }

    @Override
    public AiRagRebuildVO rebuildIndex() {
        return aiProviderService.rebuildKnowledge();
    }

    private void invalidateKnowledgeAfterCommit() {
        knowledgeService.advanceContentVersion();
        redisUtils.afterCommit(knowledgeService::invalidateIndex);
    }

    private String normalizeRequiredCategory(String raw) {
        String value = clean(raw);
        if (value == null) {
            throw new BusinessException(400, "请选择知识分类");
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!AiKnowledgeDoc.VALID_CATEGORIES.contains(upper)) {
            throw new BusinessException(400, "不支持的知识分类：" + raw);
        }
        return upper;
    }

    private String cleanOptionalCategory(String raw) {
        String value = clean(raw);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!AiKnowledgeDoc.VALID_CATEGORIES.contains(upper)) {
            throw new BusinessException(400, "不支持的知识分类筛选：" + raw);
        }
        return upper;
    }

    private String normalizeTags(String raw) {
        String value = clean(raw);
        if (value == null) {
            return "";
        }
        // 统一将中文逗号与多余空格规范为英文逗号，提升关键词匹配稳定性。
        String normalized = value.replace('，', ',')
                .replaceAll("\\s*,\\s*", ",")
                .replaceAll(",+", ",")
                .replaceAll("^,|,$", "");
        return truncate(normalized, 255);
    }

    private String resolveImportedTitle(String explicitTitle, String filename, String content) {
        String custom = clean(explicitTitle);
        if (custom != null) {
            return truncate(custom, 150);
        }
        // 若正文首行是 Markdown 一级标题则优先采用，否则去掉文件扩展名作为标题。
        String firstLine = content.lines().findFirst().orElse("").trim();
        if (firstLine.startsWith("# ") && firstLine.length() > 2) {
            return truncate(firstLine.substring(2).trim(), 150);
        }
        int dot = filename.lastIndexOf('.');
        String stem = dot > 0 ? filename.substring(0, dot) : filename;
        return truncate(stem.isBlank() ? "导入知识文档" : stem.trim(), 150);
    }

    private String stripPathPrefix(String filename) {
        int slash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        return slash >= 0 ? filename.substring(slash + 1) : filename;
    }

    private String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int maxLen) {
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

}
