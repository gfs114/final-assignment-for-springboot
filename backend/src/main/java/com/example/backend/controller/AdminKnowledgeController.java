package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminKnowledgeDocQueryDTO;
import com.example.backend.dto.AdminKnowledgeDocSaveDTO;
import com.example.backend.dto.AdminKnowledgeSearchDTO;
import com.example.backend.dto.AdminKnowledgeStatusDTO;
import com.example.backend.service.AdminKnowledgeService;
import com.example.backend.vo.AdminKnowledgeDocVO;
import com.example.backend.vo.AdminKnowledgeSearchVO;
import com.example.backend.vo.AdminKnowledgeSummaryVO;
import com.example.backend.vo.AiRagRebuildVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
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
import org.springframework.web.multipart.MultipartFile;

/**
 * 管理员专属 RAG 知识库管理接口：提供自定义知识文档增删改、启停、Markdown/TXT 导入、
 * 实时召回测试与一键重建向量/混合索引。
 */
@RestController
@RequestMapping("/api/admin/knowledge")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminKnowledgeController {

    private final AdminKnowledgeService adminKnowledgeService;

    @GetMapping("/summary")
    public JsonResult<AdminKnowledgeSummaryVO> getSummary() {
        return JsonResult.success("查询成功", adminKnowledgeService.getSummary());
    }

    @GetMapping("/docs")
    public JsonResult<PageVO<AdminKnowledgeDocVO>> pageDocs(@Valid AdminKnowledgeDocQueryDTO query) {
        return JsonResult.success("查询成功", adminKnowledgeService.pageDocs(query));
    }

    @GetMapping("/docs/{id}")
    public JsonResult<AdminKnowledgeDocVO> getDocDetail(@PathVariable Long id) {
        return JsonResult.success("查询成功", adminKnowledgeService.getDocDetail(id));
    }

    @PostMapping("/docs")
    public JsonResult<AdminKnowledgeDocVO> createDoc(@Valid @RequestBody AdminKnowledgeDocSaveDTO dto) {
        return JsonResult.success("知识文档已保存", adminKnowledgeService.createDoc(dto));
    }

    @PutMapping("/docs/{id}")
    public JsonResult<AdminKnowledgeDocVO> updateDoc(@PathVariable Long id,
                                                     @Valid @RequestBody AdminKnowledgeDocSaveDTO dto) {
        return JsonResult.success("知识文档已更新", adminKnowledgeService.updateDoc(id, dto));
    }

    @PostMapping(value = "/docs/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public JsonResult<AdminKnowledgeDocVO> importDoc(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "tags", required = false) String tags,
            @RequestParam(value = "enabled", required = false, defaultValue = "true") Boolean enabled) {
        return JsonResult.success("文档导入成功", adminKnowledgeService.importDoc(file, category, title, tags, enabled));
    }

    @PutMapping("/docs/{id}/status")
    public JsonResult<AdminKnowledgeDocVO> toggleEnabled(@PathVariable Long id,
                                                         @Valid @RequestBody AdminKnowledgeStatusDTO dto) {
        boolean enabled = Boolean.TRUE.equals(dto.getEnabled());
        return JsonResult.success(enabled ? "已启用参与 RAG 检索" : "已停用该知识文档",
                adminKnowledgeService.toggleEnabled(id, enabled));
    }

    @DeleteMapping("/docs/{id}")
    public JsonResult<Void> deleteDoc(@PathVariable Long id) {
        adminKnowledgeService.deleteDoc(id);
        return JsonResult.success("知识文档已删除", null);
    }

    @PostMapping("/search-test")
    public JsonResult<AdminKnowledgeSearchVO> testSearch(@Valid @RequestBody AdminKnowledgeSearchDTO dto) {
        return JsonResult.success("召回测试完成", adminKnowledgeService.testSearch(dto));
    }

    @PostMapping("/rebuild")
    public JsonResult<AiRagRebuildVO> rebuildIndex() {
        AiRagRebuildVO result = adminKnowledgeService.rebuildIndex();
        String msg = result.isPublished()
                ? "知识库索引已重建"
                : "已有更新的知识库索引生效，本次旧构建结果已跳过发布";
        return JsonResult.success(msg, result);
    }

}
