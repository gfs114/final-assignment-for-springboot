package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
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

    /** 在线接口协议：chat / responses / anthropic。 */
    private String openaiApiProtocol;

    /** AES-GCM 密文。NULL 仅在地址与环境配置一致时继承环境密钥，空串表示显式清空。 */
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

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

}
