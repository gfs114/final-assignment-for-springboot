package com.example.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 后台管理员实时切换 AI 引擎入参。
 */
@Data
public class AiProviderSwitchDTO {

    @NotBlank(message = "请选择模型提供方")
    @Pattern(regexp = "^(openai|ollama)$", message = "模型提供方仅支持 openai 或 ollama")
    private String provider;

}
