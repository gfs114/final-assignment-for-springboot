package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** AI 助手运行时动态配置实体（固定单行 id = 1）。 */
@Data
@TableName("ai_runtime_config")
public class AiRuntimeConfig {

    public static final int SINGLETON_ID = 1;

    @TableId(type = IdType.INPUT)
    private Integer id;

    private String openaiBaseUrl;

    /** AES-GCM 密文；NULL 表示沿用环境变量，空串表示显式清空。 */
    private String openaiApiKeyEnc;

    private String openaiModel;

    private String openaiEmbeddingModel;

    private String ollamaBaseUrl;

    private String ollamaModel;

    private String ollamaEmbeddingModel;

    private Integer rateLimitPerMinute;

    private Integer memoryMaxMessages;

    private Long memoryTtlMinutes;

    private Long version;

    private Long updatedBy;

    private LocalDateTime updatedAt;

}
