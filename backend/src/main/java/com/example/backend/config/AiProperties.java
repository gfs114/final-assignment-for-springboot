package com.example.backend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 全站 AI 助手配置项，统一管理默认引擎、在线 OpenAI 兼容参数、本地 Ollama 参数与记忆/限流阈值。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    private String defaultProvider = "openai";
    private String providerRedisKey = "ai:config:provider";
    private volatile int rateLimitPerMinute = 20;
    private volatile int memoryMaxMessages = 12;
    private volatile long memoryTtlMinutes = 120L;
    private String vectorStorePath = "storage/ai/vector-store.json";
    private OpenAiConfig openai = new OpenAiConfig();
    private OllamaConfig ollama = new OllamaConfig();

    @Data
    public static class OpenAiConfig {
        private volatile String baseUrl = "https://api.deepseek.com";
        private volatile String apiProtocol = "chat";
        private volatile String apiKey = "";
        private volatile String model = "deepseek-chat";
        private volatile String embeddingModel = "";
    }

    @Data
    public static class OllamaConfig {
        private volatile String baseUrl = "http://localhost:11434";
        private volatile String model = "qwen2.5:7b";
        private volatile String embeddingModel = "";
    }

    public boolean isOpenAiConfigured() {
        return openai != null && openai.getApiKey() != null && !openai.getApiKey().isBlank();
    }

}
