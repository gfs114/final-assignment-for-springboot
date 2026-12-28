package com.example.backend.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理后台测试 AI 引擎连通性请求体：
 * provider 留空时默认检测当前生效引擎；支持传入未保存草稿的 baseUrl / apiKey / model 进行试测，
 * 仅在在线接口地址与当前已保存配置一致时复用已存密钥。
 */
@Data
public class AiConnectionTestDTO {

    @Pattern(regexp = "^(|openai|ollama)$", message = "模型提供方仅支持 openai 或 ollama")
    private String provider;

    @Size(max = 255, message = "接口地址长度不能超过 255 个字符")
    private String baseUrl;

    @Pattern(regexp = "^(|chat|responses|anthropic)$", message = "在线接口协议仅支持 chat、responses 或 anthropic")
    private String apiProtocol;

    @Size(max = 256, message = "API Key 长度不能超过 256 个字符")
    private String apiKey;

    private boolean clearOpenaiApiKey;

    @Size(max = 120, message = "模型名称长度不能超过 120 个字符")
    private String model;

}
