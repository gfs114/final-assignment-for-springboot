package com.example.backend.dto;

import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 管理后台测试 AI 引擎连通性请求体；provider 留空时默认检测当前生效引擎。 */
@Data
public class AiConnectionTestDTO {

    @Pattern(regexp = "^(|openai|ollama)$", message = "模型提供方仅支持 openai 或 ollama")
    private String provider;

}
