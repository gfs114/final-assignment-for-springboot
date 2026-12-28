package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.dto.AiConfigUpdateDTO;
import com.example.backend.dto.AiConnectionTestDTO;
import com.example.backend.dto.AiModelListRequestDTO;
import com.example.backend.dto.AiProviderSwitchDTO;
import com.example.backend.service.AiProviderService;
import com.example.backend.vo.AiAdminConfigVO;
import com.example.backend.vo.AiAuditLogVO;
import com.example.backend.vo.AiConnectionTestVO;
import com.example.backend.vo.AiModelListVO;
import com.example.backend.vo.AiRagRebuildVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员专属 AI 引擎控制台接口：查看与热更新脱敏运行配置、实时切换在线 API / 本地 Ollama、
 * 探测引擎连通性及手动重建 RAG 知识库索引。
 */
@Validated
@RestController
@RequestMapping("/api/admin/ai")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminAiController {

    private final AiProviderService aiProviderService;

    @GetMapping("/config")
    public JsonResult<AiAdminConfigVO> getConfig() {
        return JsonResult.success("查询成功", aiProviderService.getAdminConfig());
    }

    @PutMapping("/config")
    public JsonResult<AiAdminConfigVO> updateConfig(@Valid @RequestBody AiConfigUpdateDTO dto) {
        return JsonResult.success("AI 运行参数已保存并生效", aiProviderService.updateConfig(dto));
    }

    @PostMapping("/test")
    public JsonResult<AiConnectionTestVO> testConnection(@Valid @RequestBody(required = false) AiConnectionTestDTO dto) {
        return JsonResult.success("连通性检测完成", aiProviderService.testConnection(dto));
    }

    @GetMapping("/logs")
    public JsonResult<List<AiAuditLogVO>> listAuditLogs(
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "查询条数不能小于 1")
            @Max(value = 50, message = "查询条数不能超过 50")
            int limit) {
        return JsonResult.success("查询成功", aiProviderService.listAuditLogs(limit));
    }

    @PostMapping("/models")
    public JsonResult<AiModelListVO> listModels(@Valid @RequestBody AiModelListRequestDTO dto) {
        return JsonResult.success("获取模型列表成功", aiProviderService.listAvailableModels(dto));
    }

    @PutMapping("/provider")
    public JsonResult<AiAdminConfigVO> switchProvider(@Valid @RequestBody AiProviderSwitchDTO dto) {
        AiAdminConfigVO result = aiProviderService.switchProvider(dto.getProvider());
        String msg = switch (result.getSyncStatus()) {
            case "CONFLICT" -> "检测到并发引擎切换，已同步当前生效引擎";
            case "PENDING_SYNC" -> "引擎切换已在当前节点生效，待同步至 Redis";
            default -> "AI 引擎切换成功";
        };
        return JsonResult.success(msg, result);
    }

    @PostMapping("/rag/rebuild")
    public JsonResult<AiRagRebuildVO> rebuildKnowledge() {
        AiRagRebuildVO result = aiProviderService.rebuildKnowledge();
        String msg = result.isPublished()
                ? "知识库索引已重建"
                : "已有更新的知识库索引生效，本次旧构建结果已跳过发布";
        return JsonResult.success(msg, result);
    }

}
