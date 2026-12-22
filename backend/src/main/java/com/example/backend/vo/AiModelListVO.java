package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 管理后台从云端（OpenAI 兼容接口）或本地 Ollama 拉取到的可用模型清单。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiModelListVO {

    private String provider;
    private List<String> chatModels;
    private List<String> embeddingModels;
    private List<String> allModels;
    private long latencyMs;
    private String message;

}
