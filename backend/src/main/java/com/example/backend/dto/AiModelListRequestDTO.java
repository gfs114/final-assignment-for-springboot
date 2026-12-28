package com.example.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理后台拉取云端或本地可用模型列表请求体：
 * 允许临时地址和密钥，仅在在线接口地址与当前配置一致时复用已保存的密钥。
 */
@Data
public class AiModelListRequestDTO {

    @NotBlank(message = "模型提供方不能为空")
    @Pattern(regexp = "^(openai|ollama)$", message = "模型提供方仅支持 openai 或 ollama")
    private String provider;

    @Size(max = 255, message = "接口地址长度不能超过 255 个字符")
    private String baseUrl;

    @Pattern(regexp = "^(|chat|responses|anthropic)$", message = "在线接口协议仅支持 chat、responses 或 anthropic")
    private String apiProtocol;

    @Size(max = 256, message = "API Key 长度不能超过 256 个字符")
    private String apiKey;

    private boolean clearOpenaiApiKey;

}
