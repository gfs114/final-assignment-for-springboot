package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 管理端 AI 引擎、运行时参数与知识库状态视图，严禁包含任何 API Key 明文。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiAdminConfigVO {

    private long configVersion;
    private String activeProvider;
    private boolean openaiConfigured;
    private String openaiApiKeyMasked = "";
    private String openaiBaseUrl;
    private String openaiApiProtocol = "chat";
    private String openaiModel;
    private String openaiEmbeddingModel = "";
    private String ollamaBaseUrl;
    private String ollamaModel;
    private String ollamaEmbeddingModel = "";
    private int rateLimitPerMinute = 20;
    private int memoryMaxMessages = 12;
    private long memoryTtlMinutes = 120L;
    private String ragMode;
    private int ragDocumentCount;
    private LocalDateTime ragUpdatedAt;
    private LocalDateTime configUpdatedAt;
    /** 同步状态：SYNCED（查询）/ APPLIED（已生效）/ CONFLICT（并发冲突已回同步权威值）/ PENDING_SYNC（本节点生效待同步 Redis）。 */
    private String syncStatus = "SYNCED";

    public AiAdminConfigVO(
            String activeProvider,
            boolean openaiConfigured,
            String openaiBaseUrl,
            String openaiModel,
            String ollamaBaseUrl,
            String ollamaModel,
            String ragMode,
            int ragDocumentCount,
            LocalDateTime ragUpdatedAt) {
        this(0L, activeProvider, openaiConfigured, "", openaiBaseUrl, "chat", openaiModel, "",
                ollamaBaseUrl, ollamaModel, "", 20, 12, 120L,
                ragMode, ragDocumentCount, ragUpdatedAt, null, "SYNCED");
    }

    public AiAdminConfigVO(
            String activeProvider,
            boolean openaiConfigured,
            String openaiBaseUrl,
            String openaiModel,
            String ollamaBaseUrl,
            String ollamaModel,
            String ragMode,
            int ragDocumentCount,
            LocalDateTime ragUpdatedAt,
            String syncStatus) {
        this(0L, activeProvider, openaiConfigured, "", openaiBaseUrl, "chat", openaiModel, "",
                ollamaBaseUrl, ollamaModel, "", 20, 12, 120L,
                ragMode, ragDocumentCount, ragUpdatedAt, null, syncStatus);
    }

}
