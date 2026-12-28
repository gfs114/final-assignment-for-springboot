package com.example.backend.config;

import com.example.backend.service.ai.AnthropicMessagesChatModel;
import com.example.backend.service.ai.OpenAiResponsesChatModel;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.Executor;

/**
 * Spring AI 2.0 双引擎显式装配：同时注册 OpenAI 兼容在线模型与本地 Ollama 模型，
 * 同时为同步 RestClient 与流式 WebClient 配置连接及读取超时，避免慢响应长时间挂死连接。
 */
@Configuration
public class AiConfig {

    public static final String PROTOCOL_CHAT = "chat";
    public static final String PROTOCOL_RESPONSES = "responses";
    public static final String PROTOCOL_ANTHROPIC = "anthropic";

    public static final Duration CHAT_TIMEOUT = Duration.ofSeconds(90);
    public static final Duration EMBEDDING_TIMEOUT = Duration.ofSeconds(12);
    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    public static String normalizeProtocol(String raw) {
        if (raw == null || raw.isBlank()) {
            return PROTOCOL_CHAT;
        }
        String lower = raw.trim().toLowerCase();
        if (PROTOCOL_RESPONSES.equals(lower) || PROTOCOL_ANTHROPIC.equals(lower)) {
            return lower;
        }
        return PROTOCOL_CHAT;
    }

    @Bean("openAiChatModel")
    public ChatModel openAiChatModel(AiProperties properties) {
        AiProperties.OpenAiConfig cfg = properties.getOpenai();
        return createOnlineChatModel(cfg.getApiProtocol(), cfg.getBaseUrl(), cfg.getApiKey(), cfg.getModel(), CHAT_TIMEOUT);
    }

    /** 按协议类型构造在线对话模型，统一兼容 OpenAI Chat、OpenAI Responses 与 Anthropic Messages。 */
    public static ChatModel createOnlineChatModel(
            String protocol, String baseUrl, String apiKey, String model, Duration timeout) {
        String normalized = normalizeProtocol(protocol);
        if (PROTOCOL_RESPONSES.equals(normalized)) {
            return new OpenAiResponsesChatModel(baseUrl, apiKey, model, CONNECT_TIMEOUT, timeout);
        }
        if (PROTOCOL_ANTHROPIC.equals(normalized)) {
            return new AnthropicMessagesChatModel(baseUrl, apiKey, model, CONNECT_TIMEOUT, timeout);
        }
        String chatBase = stripChatCompletionsSuffix(baseUrl);
        return createOpenAiChatModel(chatBase, apiKey, model, timeout);
    }

    private static String stripChatCompletionsSuffix(String baseUrl) {
        if (baseUrl == null) {
            return "";
        }
        String trimmed = baseUrl.trim().replaceAll("/+$", "");
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed.substring(0, trimmed.length() - "/chat/completions".length());
        }
        return trimmed;
    }

    /** 构造带超时配置的 OpenAI 兼容对话模型，供启动装配与管理后台热更新复用。 */
    public static OpenAiChatModel createOpenAiChatModel(
            String baseUrl, String apiKey, String model, Duration timeout) {
        String effectiveKey = (apiKey != null && !apiKey.isBlank()) ? apiKey.trim() : "unconfigured-placeholder";
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .baseUrl(baseUrl)
                .apiKey(effectiveKey)
                .model(model)
                .temperature(0.3)
                .timeout(timeout)
                .build();
        return OpenAiChatModel.builder()
                .options(options)
                .build();
    }

    @Bean("ollamaChatModel")
    public ChatModel ollamaChatModel(AiProperties properties) {
        AiProperties.OllamaConfig cfg = properties.getOllama();
        return createOllamaChatModel(cfg.getBaseUrl(), cfg.getModel(), CONNECT_TIMEOUT, CHAT_TIMEOUT);
    }

    /** 构造带同步 RestClient 与流式 WebClient 双重超时的 OllamaChatModel（同时供慢服务超时回归测试复用）。 */
    public static OllamaChatModel createOllamaChatModel(
            String baseUrl, String model, Duration connectTimeout, Duration readTimeout) {
        OllamaApi api = OllamaApi.builder()
                .baseUrl(baseUrl)
                .restClientBuilder(buildRestClient(connectTimeout, readTimeout))
                .webClientBuilder(buildWebClient(connectTimeout, readTimeout))
                .build();
        OllamaChatOptions options = OllamaChatOptions.builder()
                .model(model)
                .temperature(0.3)
                .build();
        return OllamaChatModel.builder()
                .ollamaApi(api)
                .options(options)
                .build();
    }

    // Spring 按 EmbeddingModel 类型匹配依赖，Optional 只在知识库的注入端使用。
    @Bean("openAiEmbeddingModel")
    public @Nullable EmbeddingModel openAiEmbeddingModel(AiProperties properties) {
        AiProperties.OpenAiConfig cfg = properties.getOpenai();
        return createOpenAiEmbeddingModel(cfg.getBaseUrl(), cfg.getApiKey(), cfg.getEmbeddingModel(), EMBEDDING_TIMEOUT);
    }

    /** 构造在线向量模型，未配置密钥或向量模型名时返回 null 以便自动降级关键词检索。 */
    public static @Nullable EmbeddingModel createOpenAiEmbeddingModel(
            String baseUrl, String apiKey, String embeddingModel, Duration timeout) {
        if (apiKey == null || apiKey.isBlank() || embeddingModel == null || embeddingModel.isBlank()) {
            return null;
        }
        OpenAiEmbeddingOptions options = OpenAiEmbeddingOptions.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey.trim())
                .model(embeddingModel.trim())
                .timeout(timeout)
                .build();
        return OpenAiEmbeddingModel.builder().options(options).build();
    }

    @Bean("ollamaEmbeddingModel")
    public @Nullable EmbeddingModel ollamaEmbeddingModel(AiProperties properties) {
        AiProperties.OllamaConfig cfg = properties.getOllama();
        return createOllamaEmbeddingModel(cfg.getBaseUrl(), cfg.getEmbeddingModel(), CONNECT_TIMEOUT, EMBEDDING_TIMEOUT);
    }

    /** 构造本地 Ollama 向量模型，未配置向量模型名时返回 null。 */
    public static @Nullable EmbeddingModel createOllamaEmbeddingModel(
            String baseUrl, String embeddingModel, Duration connectTimeout, Duration readTimeout) {
        if (embeddingModel == null || embeddingModel.isBlank()) {
            return null;
        }
        OllamaApi api = OllamaApi.builder()
                .baseUrl(baseUrl)
                .restClientBuilder(buildRestClient(connectTimeout, readTimeout))
                .webClientBuilder(buildWebClient(connectTimeout, readTimeout))
                .build();
        OllamaEmbeddingOptions options = OllamaEmbeddingOptions.builder()
                .model(embeddingModel.trim())
                .build();
        return OllamaEmbeddingModel.builder()
                .ollamaApi(api)
                .options(options)
                .build();
    }

    private static RestClient.Builder buildRestClient(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connectTimeout.toMillis());
        factory.setReadTimeout((int) readTimeout.toMillis());
        return RestClient.builder().requestFactory(factory);
    }

    // Ollama 流式聊天走 WebClient 链路，显式设置连接与读取超时确保慢响应在底层 HTTP 阶段超时退出。
    private static WebClient.Builder buildWebClient(Duration connectTimeout, Duration readTimeout) {
        HttpClient jdkClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpConnector connector = new JdkClientHttpConnector(jdkClient);
        connector.setReadTimeout(readTimeout);
        return WebClient.builder().clientConnector(connector);
    }

    @Bean("aiStreamExecutor")
    public Executor aiStreamExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(16);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("ai-sse-");
        executor.initialize();
        return executor;
    }

    @Bean("aiRagExecutor")
    public Executor aiRagExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("ai-rag-");
        executor.initialize();
        return executor;
    }

}
