package com.example.backend;

import com.example.backend.config.AiProperties;
import com.example.backend.dto.AdminKnowledgeDocSaveDTO;
import com.example.backend.entity.AiKnowledgeDoc;
import com.example.backend.entity.User;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.AiKnowledgeDocMapper;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.UserService;
import com.example.backend.service.impl.AdminKnowledgeServiceImpl;
import com.example.backend.service.impl.AiKnowledgeServiceImpl;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.AdminKnowledgeDocVO;
import com.example.backend.vo.AdminKnowledgeSearchVO;
import com.example.backend.vo.AiRagRebuildVO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 后台知识库管理与 RAG 切片/召回调试单元测试。 */
class AdminKnowledgeUnitTest {

    @Test
    void customKnowledgeDocsAreIndexedAndRetrievableViaDebugSearch() {
        ArticleMapper articleMapper = mock(ArticleMapper.class);
        AiKnowledgeDocMapper docMapper = mock(AiKnowledgeDocMapper.class);
        when(articleMapper.selectList(any())).thenReturn(List.of());

        AiKnowledgeDoc doc = new AiKnowledgeDoc();
        doc.setId(42L);
        doc.setTitle("OLED 高频调光选购科普");
        doc.setCategory(AiKnowledgeDoc.CATEGORY_HARDWARE_GLOSSARY);
        doc.setTags("LTPO,PWM调光,护眼屏");
        doc.setEnabled(1);
        doc.setContent("## 护眼屏核心指标\n\n选购手机屏幕时优先查看 2160Hz 以上高频 PWM 调光或全亮度类 DC 调光，搭配 LTPO 可兼顾流畅与省电。");
        when(docMapper.selectList(any())).thenReturn(List.of(doc));

        AiProperties properties = new AiProperties();
        AiKnowledgeServiceImpl service = new AiKnowledgeServiceImpl(
                articleMapper, Optional.of(docMapper), properties, Optional.empty(), Optional.empty());

        AiRagRebuildVO rebuild = service.rebuildIndex();
        assertEquals(1, rebuild.getKnowledgeDocCount());
        assertEquals("keyword_fallback", rebuild.getRagMode());

        AdminKnowledgeSearchVO search = service.debugSearch("高频 PWM 调光", 5, AiProviderService.PROVIDER_OPENAI);
        assertEquals("keyword_fallback", search.getRagMode());
        assertFalse(search.getHits().isEmpty());
        assertEquals("knowledge", search.getHits().get(0).getSourceType());
        assertEquals("OLED 高频调光选购科普", search.getHits().get(0).getTitle());
        assertEquals("KEYWORD", search.getHits().get(0).getMatchType());
    }

    @Test
    void longKnowledgeContentSplitsWithOverlapAtNaturalBoundaries() {
        String paragraph = "这是一段用于测试知识库长文档平滑切片的数码硬件科普文字。".repeat(25);
        int chunks = AiKnowledgeServiceImpl.estimateKnowledgeChunkCount(paragraph);
        assertTrue(chunks >= 2, "超过 500 字的单节正文应被拆分为多个带重叠窗口的切片");
    }

    @Test
    void createToggleAndDeleteWriteAuditLogsAndInvalidateIndex() {
        AiKnowledgeDocMapper docMapper = mock(AiKnowledgeDocMapper.class);
        ArticleMapper articleMapper = mock(ArticleMapper.class);
        AiKnowledgeService knowledgeService = mock(AiKnowledgeService.class);
        AiProviderService providerService = mock(AiProviderService.class);
        UserService userService = mock(UserService.class);
        RedisUtils redisUtils = mock(RedisUtils.class);

        User admin = new User();
        admin.setId(9L);
        when(userService.getCurrentUser()).thenReturn(admin);
        doAnswer(inv -> {
            inv.<Runnable>getArgument(0).run();
            return null;
        }).when(redisUtils).afterCommit(any(Runnable.class));

        doAnswer(inv -> {
            AiKnowledgeDoc entity = inv.getArgument(0);
            entity.setId(101L);
            return 1;
        }).when(docMapper).insert(any(AiKnowledgeDoc.class));

        AdminKnowledgeDocVO detail = new AdminKnowledgeDocVO();
        detail.setId(101L);
        detail.setTitle("显卡显存选购参考");
        detail.setCategory(AiKnowledgeDoc.CATEGORY_BUYING_GUIDE);
        detail.setContent("## 显存选择\n\n2K 游戏建议 12GB 显存起步。");
        detail.setEnabled(true);
        when(docMapper.selectAdminDocById(101L)).thenReturn(detail);

        AdminKnowledgeServiceImpl service = new AdminKnowledgeServiceImpl(
                docMapper, articleMapper, knowledgeService, providerService, userService, redisUtils);

        AdminKnowledgeDocSaveDTO dto = new AdminKnowledgeDocSaveDTO();
        dto.setTitle("显卡显存选购参考");
        dto.setCategory("buying_guide");
        dto.setTags("显卡，显存，2K游戏");
        dto.setContent("## 显存选择\n\n2K 游戏建议 12GB 显存起步。");
        dto.setEnabled(true);

        AdminKnowledgeDocVO created = service.createDoc(dto);
        assertEquals(101L, created.getId());
        assertEquals(1, created.getChunkCount());
        verify(docMapper).insertKnowledgeAuditLog(eq(9L), eq(101L), eq("CREATE_KNOWLEDGE_DOC"), contains("显卡显存选购参考"));
        verify(knowledgeService).invalidateIndex();

        AiKnowledgeDoc existing = new AiKnowledgeDoc();
        existing.setId(101L);
        existing.setTitle("显卡显存选购参考");
        existing.setEnabled(1);
        when(docMapper.selectById(101L)).thenReturn(existing);

        service.toggleEnabled(101L, false);
        assertEquals(0, existing.getEnabled());
        verify(docMapper).insertKnowledgeAuditLog(eq(9L), eq(101L), eq("TOGGLE_KNOWLEDGE_DOC"), contains("停用"));

        service.deleteDoc(101L);
        verify(docMapper).deleteById(101L);
        verify(docMapper).insertKnowledgeAuditLog(eq(9L), eq(101L), eq("DELETE_KNOWLEDGE_DOC"), contains("删除"));
    }

    @Test
    void importDocValidatesFileTypeAndExtractsMarkdownHeading() {
        AiKnowledgeDocMapper docMapper = mock(AiKnowledgeDocMapper.class);
        ArticleMapper articleMapper = mock(ArticleMapper.class);
        AiKnowledgeService knowledgeService = mock(AiKnowledgeService.class);
        AiProviderService providerService = mock(AiProviderService.class);
        UserService userService = mock(UserService.class);
        RedisUtils redisUtils = mock(RedisUtils.class);

        User admin = new User();
        admin.setId(5L);
        when(userService.getCurrentUser()).thenReturn(admin);
        doAnswer(inv -> {
            inv.<Runnable>getArgument(0).run();
            return null;
        }).when(redisUtils).afterCommit(any(Runnable.class));

        AdminKnowledgeServiceImpl service = new AdminKnowledgeServiceImpl(
                docMapper, articleMapper, knowledgeService, providerService, userService, redisUtils);

        MockMultipartFile invalid = new MockMultipartFile(
                "file", "malware.exe", "application/octet-stream", "abc".getBytes(StandardCharsets.UTF_8));
        assertThrows(BusinessException.class, () -> service.importDoc(invalid, "FAQ", "", "", true));

        String md = "\uFEFF# 蓝牙耳机降噪实测笔记\n\n## 地铁降噪\n\n入耳式主动降噪在低频段优势明显。";
        MockMultipartFile validMd = new MockMultipartFile(
                "file", "anc-note.md", "text/markdown", md.getBytes(StandardCharsets.UTF_8));

        doAnswer(inv -> {
            AiKnowledgeDoc entity = inv.getArgument(0);
            entity.setId(202L);
            return 1;
        }).when(docMapper).insert(any(AiKnowledgeDoc.class));
        AdminKnowledgeDocVO importedVo = new AdminKnowledgeDocVO();
        importedVo.setId(202L);
        importedVo.setTitle("蓝牙耳机降噪实测笔记");
        importedVo.setContent(md.substring(1));
        when(docMapper.selectAdminDocById(anyLong())).thenReturn(importedVo);

        AdminKnowledgeDocVO result = service.importDoc(validMd, "HARDWARE_GLOSSARY", "", "蓝牙耳机，ANC", true);
        assertEquals("蓝牙耳机降噪实测笔记", result.getTitle());

        ArgumentCaptor<AiKnowledgeDoc> captor = ArgumentCaptor.forClass(AiKnowledgeDoc.class);
        verify(docMapper).insert(captor.capture());
        assertEquals("蓝牙耳机降噪实测笔记", captor.getValue().getTitle());
        assertEquals("anc-note.md", captor.getValue().getSourceFilename());
        assertEquals("蓝牙耳机,ANC", captor.getValue().getTags());
        verify(docMapper).insertKnowledgeAuditLog(eq(5L), eq(202L), eq("IMPORT_KNOWLEDGE_DOC"), contains("anc-note.md"));
    }

}
