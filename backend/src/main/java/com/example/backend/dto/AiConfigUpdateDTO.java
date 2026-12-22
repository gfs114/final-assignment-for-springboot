package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 管理后台更新 AI 运行时参数请求体，所有字段均经双端校验，密钥留空时保持原有配置不变。 */
@Data
public class AiConfigUpdateDTO {

    @NotBlank(message = "在线接口地址不能为空")
    @Size(max = 255, message = "在线接口地址长度不能超过 255 个字符")
    private String openaiBaseUrl;

    @Size(max = 256, message = "API Key 长度不能超过 256 个字符")
    private String openaiApiKey;

    private boolean clearOpenaiApiKey;

    @NotBlank(message = "在线对话模型不能为空")
    @Size(max = 120, message = "在线对话模型名称不能超过 120 个字符")
    private String openaiModel;

    @Size(max = 120, message = "在线向量模型名称不能超过 120 个字符")
    private String openaiEmbeddingModel;

    @NotBlank(message = "本地 Ollama 地址不能为空")
    @Size(max = 255, message = "本地 Ollama 地址长度不能超过 255 个字符")
    private String ollamaBaseUrl;

    @NotBlank(message = "本地 Ollama 对话模型不能为空")
    @Size(max = 120, message = "本地 Ollama 模型名称不能超过 120 个字符")
    private String ollamaModel;

    @Size(max = 120, message = "本地 Ollama 向量模型名称不能超过 120 个字符")
    private String ollamaEmbeddingModel;

    @NotNull(message = "每分钟限流次数不能为空")
    @Min(value = 1, message = "每分钟限流次数至少为 1")
    @Max(value = 300, message = "每分钟限流次数不能超过 300")
    private Integer rateLimitPerMinute;

    @NotNull(message = "记忆保留条数不能为空")
    @Min(value = 2, message = "记忆保留条数至少为 2")
    @Max(value = 40, message = "记忆保留条数不能超过 40")
    private Integer memoryMaxMessages;

    @NotNull(message = "记忆有效期不能为空")
    @Min(value = 5, message = "记忆有效期至少为 5 分钟")
    @Max(value = 1440, message = "记忆有效期不能超过 1440 分钟")
    private Long memoryTtlMinutes;

}
