package com.example.backend.service.impl;

import com.example.backend.config.AiConfig;
import com.example.backend.config.AiProperties;
import com.example.backend.dto.AiConfigUpdateDTO;
import com.example.backend.dto.AiModelListRequestDTO;
import com.example.backend.entity.AiRuntimeConfig;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.AiAuditLogMapper;
import com.example.backend.mapper.AiRuntimeConfigMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.UserService;
import com.example.backend.util.AiSecretCipher;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.AiAdminConfigVO;
import com.example.backend.vo.AiConnectionTestVO;
import com.example.backend.vo.AiModelListVO;
import com.example.backend.vo.AiRagRebuildVO;
import com.example.backend.vo.AiStatusVO;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 双引擎运行时路由与动态配置实现：
 * 1. 引擎切换采用带版本校验的 Redis Lua 原子读取与原子 CAS 更新，如实回传 APPLIED / CONFLICT / PENDING_SYNC；
 * 2. 运行参数（在线 API 地址/密文密钥/模型、Ollama 地址/模型、限流与记忆阈值）落库 ai_runtime_config，
 *    在事务提交后热更新内存配置与 Spring AI 模型实例，重启自动恢复；
 * 3. 知识库两阶段重建如实回传 PUBLISHED / SUPERSEDED，连通性测试严格不泄露密钥。
 */
@Slf4j
@Service
public class AiProviderServiceImpl implements AiProviderService {

    /** 原子读取当前引擎与版本号，格式为 JSON 字符串 "provider|version"，确保两者来自同一 Redis 快照。 */
    private static final RedisScript<String> READ_STATE_SCRIPT = RedisScript.of("""
            local cur = redis.call('GET', KEYS[1])
            local ver = tonumber(redis.call('GET', KEYS[2]) or '0')
            local raw = cur and string.gsub(cur, '^"(.*)"$', '%1') or ''
            return '"' .. raw .. '|' .. tostring(ver) .. '"'
            """, String.class);

    /**
     * 统一原子 CAS 发布脚本（首次提交与失败重试共用）：
     * 仅当远端值仍为空或预期旧值且版本号等于基线版本时才写入并递增版本号；
     * 若已有并发更新则拒绝覆盖，直接返回远端权威配置。
     */
    private static final RedisScript<String> CAS_PUBLISH_SCRIPT = RedisScript.of("""
            local cur = redis.call('GET', KEYS[1])
            local ver = tonumber(redis.call('GET', KEYS[2]) or '0')
            if (not cur or cur == ARGV[2]) and ver == tonumber(ARGV[3]) then
              redis.call('SET', KEYS[1], ARGV[1])
              redis.call('INCR', KEYS[2])
              return ARGV[1]
            end
            return cur or ARGV[1]
            """, String.class);

    private record ProviderSnapshot(String provider, long version) {
    }

    private record PublishResult(String authoritativeProvider, String syncStatus) {
    }

    private record RuntimeSettings(
            String openaiBaseUrl,
            String openaiApiKey,
            String openaiModel,
            String openaiEmbeddingModel,
            String ollamaBaseUrl,
            String ollamaModel,
            String ollamaEmbeddingModel,
            int rateLimitPerMinute,
            int memoryMaxMessages,
            long memoryTtlMinutes,
            LocalDateTime updatedAt
    ) {
        boolean openaiConfigured() {
            return openaiApiKey != null && !openaiApiKey.isBlank();
        }
    }

    private final AiProperties aiProperties;
    private final RedisUtils redisUtils;
    private final AiKnowledgeService knowledgeService;
    private final UserService userService;
    private final AiAuditLogMapper auditLogMapper;
    private final TransactionTemplate transactionTemplate;
    private final AiRuntimeConfigMapper runtimeConfigMapper;
    private final AiSecretCipher secretCipher;
    private final String envDefaultOpenAiKey;
    private final Object configLock = new Object();

    private volatile ChatModel openAiChatModel;
    private volatile ChatModel ollamaChatModel;
    private volatile LocalDateTime configUpdatedAt;

    private final HttpClient probeClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper json = new ObjectMapper();
    private String fallbackProvider;
    private boolean pendingWrite;
    private String pendingPrevious;
    private long pendingBaseVersion;

    public AiProviderServiceImpl(
            AiProperties aiProperties,
            RedisUtils redisUtils,
            AiKnowledgeService knowledgeService,
            UserService userService,
            AiAuditLogMapper auditLogMapper,
            @Qualifier("openAiChatModel") ChatModel openAiChatModel,
            @Qualifier("ollamaChatModel") ChatModel ollamaChatModel) {
        this(aiProperties, redisUtils, knowledgeService, userService, auditLogMapper,
                openAiChatModel, ollamaChatModel, null, null, null);
    }

    public AiProviderServiceImpl(
            AiProperties aiProperties,
            RedisUtils redisUtils,
            AiKnowledgeService knowledgeService,
            UserService userService,
            AiAuditLogMapper auditLogMapper,
            @Qualifier("openAiChatModel") ChatModel openAiChatModel,
            @Qualifier("ollamaChatModel") ChatModel ollamaChatModel,
            TransactionTemplate transactionTemplate) {
        this(aiProperties, redisUtils, knowledgeService, userService, auditLogMapper,
                openAiChatModel, ollamaChatModel, transactionTemplate, null, null);
    }

    @Autowired
    public AiProviderServiceImpl(
            AiProperties aiProperties,
            RedisUtils redisUtils,
            AiKnowledgeService knowledgeService,
            UserService userService,
            AiAuditLogMapper auditLogMapper,
            @Qualifier("openAiChatModel") ChatModel openAiChatModel,
            @Qualifier("ollamaChatModel") ChatModel ollamaChatModel,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) AiRuntimeConfigMapper runtimeConfigMapper,
            @Autowired(required = false) AiSecretCipher secretCipher) {
        this.aiProperties = aiProperties;
        this.redisUtils = redisUtils;
        this.knowledgeService = knowledgeService;
        this.userService = userService;
        this.auditLogMapper = auditLogMapper;
        this.openAiChatModel = openAiChatModel;
        this.ollamaChatModel = ollamaChatModel;
        this.transactionTemplate = transactionTemplate;
        this.runtimeConfigMapper = runtimeConfigMapper;
        this.secretCipher = secretCipher;
        this.envDefaultOpenAiKey = aiProperties.getOpenai() != null && aiProperties.getOpenai().getApiKey() != null
                ? aiProperties.getOpenai().getApiKey().trim()
                : "";
        this.fallbackProvider = normalizeProvider(aiProperties.getDefaultProvider(), PROVIDER_OPENAI);
    }

    /** 启动时加载数据库持久化的动态 AI 配置，避免后端重启后后台修改的参数丢失。 */
    @PostConstruct
    void loadPersistedRuntimeConfig() {
        if (runtimeConfigMapper == null) {
            return;
        }
        try {
            AiRuntimeConfig saved = runtimeConfigMapper.selectSingleton();
            if (saved == null) {
                return;
            }
            RuntimeSettings loaded = toRuntimeSettings(saved);
            applyRuntimeSettings(loaded);
            log.info("已加载数据库持久化的 AI 运行时配置（version={}）", saved.getVersion());
        } catch (Exception ex) {
            log.warn("启动加载 AI 动态配置失败，沿用默认配置: {}", ex.getMessage());
        }
    }

    @Override
    public synchronized String getActiveProvider() {
        // 提交后 Redis 暂时不可写时，采用与首次发布一致的带版本 Lua 原子 CAS 重试，避免多实例并发覆盖。
        if (pendingWrite) {
            retryPendingPublish();
            return fallbackProvider;
        }
        try {
            Object cached = redisUtils.get(aiProperties.getProviderRedisKey());
            if (cached instanceof String text && isValidProvider(text)) {
                fallbackProvider = text;
                return text;
            }
            String defaultProvider = normalizeProvider(aiProperties.getDefaultProvider(), PROVIDER_OPENAI);
            fallbackProvider = defaultProvider;
            return defaultProvider;
        } catch (Exception ex) {
            log.warn("读取 Redis AI 引擎配置失败，使用内存/默认配置: {}", ex.getMessage());
            return normalizeProvider(fallbackProvider, PROVIDER_OPENAI);
        }
    }

    private synchronized PublishResult publishProviderCas(String provider, String previous, long baseVersion) {
        fallbackProvider = provider;
        try {
            String authoritative = redisUtils.execute(
                    CAS_PUBLISH_SCRIPT,
                    providerKeys(),
                    provider,
                    previous != null ? previous : provider,
                    baseVersion
            );
            String resolved = isValidProvider(authoritative) ? authoritative.trim().toLowerCase() : provider;
            fallbackProvider = resolved;
            pendingWrite = false;
            pendingPrevious = null;
            pendingBaseVersion = 0L;
            boolean matched = resolved.equals(provider);
            return new PublishResult(resolved, matched ? "APPLIED" : "CONFLICT");
        } catch (Exception ex) {
            pendingWrite = true;
            pendingPrevious = previous;
            pendingBaseVersion = baseVersion;
            log.warn("AI 引擎配置已在本实例生效，Redis 原子 CAS 同步待重试");
            return new PublishResult(provider, "PENDING_SYNC");
        }
    }

    private synchronized void retryPendingPublish() {
        publishProviderCas(fallbackProvider, pendingPrevious, pendingBaseVersion);
    }

    private List<String> providerKeys() {
        String key = aiProperties.getProviderRedisKey();
        return List.of(key, key + ":ver");
    }

    /** 原子读取当前生效提供方及对应版本号，保证 switchProvider 的 CAS 基线来自同一时刻。 */
    private ProviderSnapshot readProviderSnapshot() {
        String defaultProvider = normalizeProvider(aiProperties.getDefaultProvider(), PROVIDER_OPENAI);
        try {
            String raw = redisUtils.execute(READ_STATE_SCRIPT, providerKeys());
            if (raw != null && raw.contains("|")) {
                int idx = raw.lastIndexOf('|');
                String p = raw.substring(0, idx).trim();
                long ver = Long.parseLong(raw.substring(idx + 1).trim());
                String resolved = isValidProvider(p) ? p.toLowerCase() : defaultProvider;
                fallbackProvider = resolved;
                return new ProviderSnapshot(resolved, ver);
            }
        } catch (Exception ex) {
            log.debug("原子读取 Redis 引擎快照失败，回退普通读取: {}", ex.getMessage());
        }
        return new ProviderSnapshot(getActiveProvider(), 0L);
    }

    @Override
    public ActiveModel resolveActiveModel() {
        return resolveModelForProvider(getActiveProvider());
    }

    @Override
    public ActiveModel resolveModelForProvider(String provider) {
        String normalized = normalizeProvider(provider, PROVIDER_OPENAI);
        if (PROVIDER_OLLAMA.equals(normalized)) {
            String baseUrl;
            String model;
            ChatModel chatModel;
            synchronized (configLock) {
                baseUrl = aiProperties.getOllama().getBaseUrl();
                model = aiProperties.getOllama().getModel();
                chatModel = ollamaChatModel;
            }
            return new ActiveModel(normalized, model, chatModel, hasOllamaModel(baseUrl, model));
        }
        synchronized (configLock) {
            return new ActiveModel(normalized, aiProperties.getOpenai().getModel(), openAiChatModel,
                    aiProperties.isOpenAiConfigured());
        }
    }

    // 地址存在不代表 Ollama 已启动或指定模型已下载，只查询模型清单，不触发推理或下载。
    private boolean hasOllamaModel(String baseUrl, String modelName) {
        if (modelName == null || modelName.isBlank() || baseUrl == null || baseUrl.isBlank()) return false;
        try {
            URI uri = URI.create(baseUrl.replaceAll("/+$", "") + "/api/tags");
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2)).GET().build();
            var response = probeClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return false;
            return containsOllamaModel(response.body(), modelName);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.debug("Ollama 模型清单暂不可用");
        }
        return false;
    }

    private boolean containsOllamaModel(String body, String modelName) {
        try {
            for (JsonNode model : json.readTree(body).path("models")) {
                String tag = model.path("name").asText("");
                if (tag.equals(modelName) || tag.equals(modelName + ":latest")) {
                    return true;
                }
            }
        } catch (Exception ex) {
            log.debug("解析 Ollama 模型清单失败");
        }
        return false;
    }

    @Override
    public AiStatusVO getPublicStatus() {
        ActiveModel active = resolveActiveModel();
        AiKnowledgeService.KnowledgeStatus ragStatus = knowledgeService.getStatusSnapshot(active.provider());
        return new AiStatusVO(active.provider(), active.ready(), active.name(), ragStatus.ragMode());
    }

    @Override
    public AiAdminConfigVO getAdminConfig() {
        String syncStatus = pendingWrite ? "PENDING_SYNC" : "SYNCED";
        return adminConfig(getActiveProvider(), syncStatus);
    }

    private AiAdminConfigVO adminConfig(String provider, String syncStatus) {
        RuntimeSettings snapshot = currentSettingsSnapshot();
        return buildAdminConfigVO(provider, snapshot, syncStatus);
    }

    private AiAdminConfigVO buildAdminConfigVO(String provider, RuntimeSettings settings, String syncStatus) {
        AiKnowledgeService.KnowledgeStatus ragStatus = knowledgeService.getStatusSnapshot(provider);
        return new AiAdminConfigVO(
                provider,
                settings.openaiConfigured(),
                maskApiKey(settings.openaiApiKey()),
                settings.openaiBaseUrl(),
                settings.openaiModel(),
                settings.openaiEmbeddingModel(),
                settings.ollamaBaseUrl(),
                settings.ollamaModel(),
                settings.ollamaEmbeddingModel(),
                settings.rateLimitPerMinute(),
                settings.memoryMaxMessages(),
                settings.memoryTtlMinutes(),
                ragStatus.ragMode(),
                ragStatus.documentCount(),
                ragStatus.updatedAt(),
                settings.updatedAt(),
                syncStatus
        );
    }

    private RuntimeSettings currentSettingsSnapshot() {
        synchronized (configLock) {
            AiProperties.OpenAiConfig openai = aiProperties.getOpenai();
            AiProperties.OllamaConfig ollama = aiProperties.getOllama();
            return new RuntimeSettings(
                    safeTrim(openai.getBaseUrl()),
                    safeTrim(openai.getApiKey()),
                    safeTrim(openai.getModel()),
                    safeTrim(openai.getEmbeddingModel()),
                    safeTrim(ollama.getBaseUrl()),
                    safeTrim(ollama.getModel()),
                    safeTrim(ollama.getEmbeddingModel()),
                    aiProperties.getRateLimitPerMinute(),
                    aiProperties.getMemoryMaxMessages(),
                    aiProperties.getMemoryTtlMinutes(),
                    configUpdatedAt
            );
        }
    }

    /**
     * 更新并持久化 AI 运行参数：通过单行排他锁（FOR UPDATE）串行化并发写入，
     * 在同一 MySQL 事务中保存密文配置与脱敏审计日志，待事务提交后热重建受影响的模型实例并失效过期向量索引。
     */
    @Override
    public AiAdminConfigVO updateConfig(AiConfigUpdateDTO dto) {
        String openaiBaseUrl = validateHttpUrl(dto.getOpenaiBaseUrl(), "在线接口地址");
        String ollamaBaseUrl = validateHttpUrl(dto.getOllamaBaseUrl(), "本地 Ollama 地址");
        String openaiModel = validateTextField(dto.getOpenaiModel(), "在线对话模型", true);
        String openaiEmbeddingModel = validateTextField(dto.getOpenaiEmbeddingModel(), "在线向量模型", false);
        String ollamaModel = validateTextField(dto.getOllamaModel(), "本地 Ollama 对话模型", true);
        String ollamaEmbeddingModel = validateTextField(dto.getOllamaEmbeddingModel(), "本地 Ollama 向量模型", false);
        String rawApiKey = dto.getOpenaiApiKey() == null ? "" : dto.getOpenaiApiKey().trim();
        if (containsControlChar(rawApiKey)) {
            throw new BusinessException(400, "API Key 包含非法控制字符");
        }
        if (dto.isClearOpenaiApiKey() && !rawApiKey.isEmpty()) {
            throw new BusinessException(400, "不能同时填写新密钥并勾选清空密钥");
        }

        int rateLimit = dto.getRateLimitPerMinute();
        int memoryMax = dto.getMemoryMaxMessages();
        long memoryTtl = dto.getMemoryTtlMinutes();
        Long operatorId = userService.getCurrentUser().getId();
        LocalDateTime now = LocalDateTime.now();

        AtomicReference<RuntimeSettings> nextRef = new AtomicReference<>();
        AtomicBoolean applied = new AtomicBoolean(false);

        Runnable txWork = () -> {
            AiRuntimeConfig existing = runtimeConfigMapper != null ? runtimeConfigMapper.selectSingletonForUpdate() : null;
            String nextKeyEnc;
            String effectivePlainKey;
            String keyAuditState;
            if (dto.isClearOpenaiApiKey()) {
                nextKeyEnc = "";
                effectivePlainKey = "";
                keyAuditState = "cleared";
            } else if (!rawApiKey.isEmpty()) {
                effectivePlainKey = rawApiKey;
                nextKeyEnc = encryptApiKey(rawApiKey);
                keyAuditState = "updated";
            } else {
                keyAuditState = "unchanged";
                if (existing != null) {
                    nextKeyEnc = existing.getOpenaiApiKeyEnc();
                    effectivePlainKey = resolveStoredKey(nextKeyEnc);
                } else {
                    nextKeyEnc = null;
                    effectivePlainKey = currentSettingsSnapshot().openaiApiKey();
                }
            }

            if (runtimeConfigMapper != null) {
                AiRuntimeConfig row = existing != null ? existing : new AiRuntimeConfig();
                row.setId(AiRuntimeConfig.SINGLETON_ID);
                row.setOpenaiBaseUrl(openaiBaseUrl);
                row.setOpenaiApiKeyEnc(nextKeyEnc);
                row.setOpenaiModel(openaiModel);
                row.setOpenaiEmbeddingModel(openaiEmbeddingModel);
                row.setOllamaBaseUrl(ollamaBaseUrl);
                row.setOllamaModel(ollamaModel);
                row.setOllamaEmbeddingModel(ollamaEmbeddingModel);
                row.setRateLimitPerMinute(rateLimit);
                row.setMemoryMaxMessages(memoryMax);
                row.setMemoryTtlMinutes(memoryTtl);
                row.setVersion(existing == null || existing.getVersion() == null ? 1L : existing.getVersion() + 1L);
                row.setUpdatedBy(operatorId);
                row.setUpdatedAt(now);
                if (existing == null) {
                    runtimeConfigMapper.insert(row);
                } else {
                    runtimeConfigMapper.updateById(row);
                }
            }

            // 审计日志仅记录脱敏摘要与密钥状态标识，绝不记录 API Key 明文或片段。
            String auditReason = String.format(
                    "openai=%s(%s,emb=%s), apiKey=%s, ollama=%s(%s,emb=%s), rate=%d/m, mem=%d/%dm",
                    openaiBaseUrl, openaiModel, openaiEmbeddingModel, keyAuditState,
                    ollamaBaseUrl, ollamaModel, ollamaEmbeddingModel, rateLimit, memoryMax, memoryTtl);
            if (auditReason.length() > 500) {
                auditReason = auditReason.substring(0, 500);
            }
            auditLogMapper.insertAiActionLog(operatorId, "UPDATE_CONFIG", auditReason);

            RuntimeSettings nextSettings = new RuntimeSettings(
                    openaiBaseUrl,
                    effectivePlainKey,
                    openaiModel,
                    openaiEmbeddingModel,
                    ollamaBaseUrl,
                    ollamaModel,
                    ollamaEmbeddingModel,
                    rateLimit,
                    memoryMax,
                    memoryTtl,
                    now
            );
            nextRef.set(nextSettings);
            redisUtils.afterCommit(() -> {
                applyRuntimeSettings(nextSettings);
                applied.set(true);
            });
        };

        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> txWork.run());
        } else {
            txWork.run();
        }

        String activeProvider = getActiveProvider();
        String syncStatus = pendingWrite ? "PENDING_SYNC" : "SYNCED";
        return applied.get()
                ? adminConfig(activeProvider, syncStatus)
                : buildAdminConfigVO(activeProvider, nextRef.get(), syncStatus);
    }

    /** 探测指定（或当前生效）AI 引擎的网络连通性与模型可用状态，绝不泄漏 API Key。 */
    @Override
    public AiConnectionTestVO testConnection(String requestedProvider) {
        String provider;
        if (requestedProvider == null || requestedProvider.isBlank()) {
            provider = getActiveProvider();
        } else if (isValidProvider(requestedProvider)) {
            provider = requestedProvider.trim().toLowerCase();
        } else {
            throw new BusinessException(400, "不支持的模型提供方，仅允许 openai 或 ollama");
        }
        RuntimeSettings snapshot = currentSettingsSnapshot();
        return PROVIDER_OLLAMA.equals(provider)
                ? probeOllamaConnection(snapshot)
                : probeOpenAiConnection(snapshot);
    }

    private AiConnectionTestVO probeOllamaConnection(RuntimeSettings snapshot) {
        if (snapshot.ollamaBaseUrl().isBlank() || snapshot.ollamaModel().isBlank()) {
            return new AiConnectionTestVO(PROVIDER_OLLAMA, false, false, 0L, "请先配置完整的本地 Ollama 地址与模型名称");
        }
        long start = System.nanoTime();
        try {
            URI uri = URI.create(snapshot.ollamaBaseUrl().replaceAll("/+$", "") + "/api/tags");
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4)).GET().build();
            HttpResponse<String> response = probeClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            if (response.statusCode() != 200) {
                return new AiConnectionTestVO(PROVIDER_OLLAMA, true, false, latencyMs,
                        "Ollama 服务返回 HTTP " + response.statusCode() + "，请检查服务地址");
            }
            if (containsOllamaModel(response.body(), snapshot.ollamaModel())) {
                return new AiConnectionTestVO(PROVIDER_OLLAMA, true, true, latencyMs,
                        "连接成功，本地模型 " + snapshot.ollamaModel() + " 已就绪");
            }
            return new AiConnectionTestVO(PROVIDER_OLLAMA, true, false, latencyMs,
                    "Ollama 服务已连通，但未检测到模型 " + snapshot.ollamaModel() + "，请先拉取该模型");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            return new AiConnectionTestVO(PROVIDER_OLLAMA, false, false, latencyMs, "连通性检测被中断");
        } catch (Exception ex) {
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            return new AiConnectionTestVO(PROVIDER_OLLAMA, false, false, latencyMs,
                    "无法连接本地 Ollama 服务，请检查地址及本地服务是否已启动");
        }
    }

    private AiConnectionTestVO probeOpenAiConnection(RuntimeSettings snapshot) {
        if (!snapshot.openaiConfigured()) {
            return new AiConnectionTestVO(PROVIDER_OPENAI, false, false, 0L, "尚未配置在线 API Key，请先填写并保存");
        }
        if (snapshot.openaiBaseUrl().isBlank()) {
            return new AiConnectionTestVO(PROVIDER_OPENAI, false, false, 0L, "请先配置在线接口地址");
        }
        long start = System.nanoTime();
        try {
            String normalizedBase = snapshot.openaiBaseUrl().replaceAll("/+$", "");
            String modelsUrl = normalizedBase.endsWith("/v1")
                    ? normalizedBase + "/models"
                    : normalizedBase + "/v1/models";
            HttpRequest request = HttpRequest.newBuilder(URI.create(modelsUrl))
                    .timeout(Duration.ofSeconds(5))
                    .header("Authorization", "Bearer " + snapshot.openaiApiKey())
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = probeClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            int status = response.statusCode();
            if (status == 200) {
                boolean listed = containsOpenAiModel(response.body(), snapshot.openaiModel());
                String message = listed
                        ? "连接成功，接口鉴权通过且模型 " + snapshot.openaiModel() + " 可用"
                        : "接口鉴权与连通正常（模型列表未显式返回 " + snapshot.openaiModel() + "，部分兼容网关属于正常现象）";
                return new AiConnectionTestVO(PROVIDER_OPENAI, true, true, latencyMs, message);
            }
            if (status == 401 || status == 403) {
                return new AiConnectionTestVO(PROVIDER_OPENAI, true, false, latencyMs,
                        "接口可访问，但 API Key 鉴权失败（HTTP " + status + "）");
            }
            if (status == 404) {
                return new AiConnectionTestVO(PROVIDER_OPENAI, true, false, latencyMs,
                        "主机可访问，但模型列表端点返回 HTTP 404，请确认 Base URL 路径是否正确");
            }
            return new AiConnectionTestVO(PROVIDER_OPENAI, true, false, latencyMs,
                    "在线接口返回异常状态（HTTP " + status + "）");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            return new AiConnectionTestVO(PROVIDER_OPENAI, false, false, latencyMs, "连通性检测被中断");
        } catch (Exception ex) {
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            return new AiConnectionTestVO(PROVIDER_OPENAI, false, false, latencyMs,
                    "无法连接在线接口，请检查 Base URL 与网络连通性");
        }
    }

    private boolean containsOpenAiModel(String body, String targetModel) {
        if (targetModel == null || targetModel.isBlank()) {
            return false;
        }
        return extractOpenAiModelIds(body).contains(targetModel);
    }

    /**
     * 拉取云端 OpenAI 兼容接口（/v1/models）或本地 Ollama（/api/tags）可用模型清单。
     * 支持直接使用表单中尚未保存的 baseUrl / apiKey 进行即时拉取，绝不持久化或记录临时密钥。
     */
    @Override
    public AiModelListVO listAvailableModels(AiModelListRequestDTO dto) {
        if (dto == null || !isValidProvider(dto.getProvider())) {
            throw new BusinessException(400, "不支持的模型提供方，仅允许 openai 或 ollama");
        }
        String provider = dto.getProvider().trim().toLowerCase(Locale.ROOT);
        RuntimeSettings saved = currentSettingsSnapshot();
        if (PROVIDER_OLLAMA.equals(provider)) {
            String rawBase = safeTrim(dto.getBaseUrl());
            String effectiveBase = rawBase.isEmpty()
                    ? saved.ollamaBaseUrl()
                    : validateHttpUrl(rawBase, "本地 Ollama 地址");
            if (effectiveBase.isBlank()) {
                throw new BusinessException(400, "请先填写本地 Ollama 服务地址");
            }
            return fetchOllamaModels(effectiveBase);
        }

        String rawBase = safeTrim(dto.getBaseUrl());
        String effectiveBase = rawBase.isEmpty()
                ? saved.openaiBaseUrl()
                : validateHttpUrl(rawBase, "在线接口地址");
        if (effectiveBase.isBlank()) {
            throw new BusinessException(400, "请先填写在线接口地址");
        }
        String rawKey = safeTrim(dto.getApiKey());
        if (containsControlChar(rawKey)) {
            throw new BusinessException(400, "API Key 包含非法控制字符");
        }
        if (dto.isClearOpenaiApiKey() && !rawKey.isEmpty()) {
            throw new BusinessException(400, "不能同时填写新密钥并勾选清空密钥");
        }
        String effectiveKey;
        if (!rawKey.isEmpty()) {
            effectiveKey = rawKey;
        } else if (dto.isClearOpenaiApiKey()) {
            effectiveKey = "";
        } else {
            effectiveKey = saved.openaiApiKey();
        }
        if (effectiveKey.isBlank()) {
            throw new BusinessException(400, "请先填写或保存有效的在线 API Key");
        }
        return fetchOpenAiModels(effectiveBase, effectiveKey);
    }

    private AiModelListVO fetchOpenAiModels(String baseUrl, String apiKey) {
        long start = System.nanoTime();
        String normalizedBase = baseUrl.replaceAll("/+$", "");
        String modelsUrl = normalizedBase.endsWith("/v1")
                ? normalizedBase + "/models"
                : normalizedBase + "/v1/models";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(modelsUrl))
                    .timeout(Duration.ofSeconds(8))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = probeClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            int status = response.statusCode();
            if (status == 401 || status == 403) {
                throw new BusinessException(400, "在线 API Key 鉴权失败（HTTP " + status + "），无法获取云端模型");
            }
            if (status == 404) {
                throw new BusinessException(400, "该接口未提供模型列表端点（HTTP 404），请手动填写模型名称");
            }
            if (status != 200) {
                throw new BusinessException(502, "云端模型列表接口返回异常状态（HTTP " + status + "）");
            }
            List<String> all = extractOpenAiModelIds(response.body());
            return buildModelListVO(PROVIDER_OPENAI, all, latencyMs);
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "获取云端模型列表被中断");
        } catch (Exception ex) {
            throw new BusinessException(502, "无法连接在线接口获取模型列表，请检查 Base URL 与网络连通性");
        }
    }

    private AiModelListVO fetchOllamaModels(String baseUrl) {
        long start = System.nanoTime();
        String tagsUrl = baseUrl.replaceAll("/+$", "") + "/api/tags";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(tagsUrl))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = probeClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            if (response.statusCode() != 200) {
                throw new BusinessException(502, "本地 Ollama 服务返回异常状态（HTTP " + response.statusCode() + "）");
            }
            List<String> all = extractOllamaModelIds(response.body());
            return buildModelListVO(PROVIDER_OLLAMA, all, latencyMs);
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "获取本地模型列表被中断");
        } catch (Exception ex) {
            throw new BusinessException(502, "无法连接本地 Ollama 服务，请检查服务地址与运行状态");
        }
    }

    private List<String> extractOpenAiModelIds(String body) {
        Set<String> ids = new LinkedHashSet<>();
        try {
            JsonNode root = json.readTree(body);
            JsonNode list = root.path("data").isArray() ? root.path("data") : root.path("models");
            if (list.isArray()) {
                for (JsonNode item : list) {
                    if (ids.size() >= 500) break;
                    String id = item.isTextual()
                            ? item.asText("")
                            : firstNonBlank(item.path("id").asText(""), item.path("name").asText(""));
                    if (!id.isEmpty() && id.length() <= 120 && !containsControlChar(id)) {
                        ids.add(id);
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("解析在线模型列表响应失败");
        }
        List<String> sorted = new ArrayList<>(ids);
        sorted.sort(Comparator.naturalOrder());
        return sorted;
    }

    private List<String> extractOllamaModelIds(String body) {
        Set<String> ids = new LinkedHashSet<>();
        try {
            JsonNode models = json.readTree(body).path("models");
            if (models.isArray()) {
                for (JsonNode item : models) {
                    if (ids.size() >= 500) break;
                    String name = safeTrim(item.path("name").asText(""));
                    if (!name.isEmpty() && name.length() <= 120 && !containsControlChar(name)) {
                        ids.add(name);
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("解析本地 Ollama 模型列表失败");
        }
        List<String> sorted = new ArrayList<>(ids);
        sorted.sort(Comparator.naturalOrder());
        return sorted;
    }

    private AiModelListVO buildModelListVO(String provider, List<String> allModels, long latencyMs) {
        List<String> chatModels = new ArrayList<>();
        List<String> embeddingModels = new ArrayList<>();
        for (String model : allModels) {
            if (isEmbeddingModelId(model)) {
                embeddingModels.add(model);
            } else {
                chatModels.add(model);
            }
        }
        String label = PROVIDER_OLLAMA.equals(provider) ? "本地" : "云端";
        String msg = allModels.isEmpty()
                ? label + "接口未返回可用模型，请手动输入模型名称"
                : "已获取 " + allModels.size() + " 个" + label + "模型";
        return new AiModelListVO(provider, chatModels, embeddingModels, allModels, latencyMs, msg);
    }

    private boolean isEmbeddingModelId(String id) {
        String lower = id.toLowerCase(Locale.ROOT);
        return lower.contains("embed")
                || lower.contains("bge-")
                || lower.contains("e5-")
                || lower.contains("gte-")
                || lower.contains("m3e");
    }

    private void applyRuntimeSettings(RuntimeSettings next) {
        synchronized (configLock) {
            RuntimeSettings prev = currentSettingsSnapshot();
            boolean openAiChatChanged = !Objects.equals(prev.openaiBaseUrl(), next.openaiBaseUrl())
                    || !Objects.equals(prev.openaiApiKey(), next.openaiApiKey())
                    || !Objects.equals(prev.openaiModel(), next.openaiModel());
            boolean ollamaChatChanged = !Objects.equals(prev.ollamaBaseUrl(), next.ollamaBaseUrl())
                    || !Objects.equals(prev.ollamaModel(), next.ollamaModel());
            boolean embeddingChanged = !Objects.equals(prev.openaiBaseUrl(), next.openaiBaseUrl())
                    || !Objects.equals(prev.openaiApiKey(), next.openaiApiKey())
                    || !Objects.equals(prev.openaiEmbeddingModel(), next.openaiEmbeddingModel())
                    || !Objects.equals(prev.ollamaBaseUrl(), next.ollamaBaseUrl())
                    || !Objects.equals(prev.ollamaEmbeddingModel(), next.ollamaEmbeddingModel());

            aiProperties.getOpenai().setBaseUrl(next.openaiBaseUrl());
            aiProperties.getOpenai().setApiKey(next.openaiApiKey());
            aiProperties.getOpenai().setModel(next.openaiModel());
            aiProperties.getOpenai().setEmbeddingModel(next.openaiEmbeddingModel());
            aiProperties.getOllama().setBaseUrl(next.ollamaBaseUrl());
            aiProperties.getOllama().setModel(next.ollamaModel());
            aiProperties.getOllama().setEmbeddingModel(next.ollamaEmbeddingModel());
            aiProperties.setRateLimitPerMinute(next.rateLimitPerMinute());
            aiProperties.setMemoryMaxMessages(next.memoryMaxMessages());
            aiProperties.setMemoryTtlMinutes(next.memoryTtlMinutes());
            this.configUpdatedAt = next.updatedAt();

            if (openAiChatChanged) {
                this.openAiChatModel = AiConfig.createOpenAiChatModel(
                        next.openaiBaseUrl(), next.openaiApiKey(), next.openaiModel(), AiConfig.CHAT_TIMEOUT);
            }
            if (ollamaChatChanged) {
                this.ollamaChatModel = AiConfig.createOllamaChatModel(
                        next.ollamaBaseUrl(), next.ollamaModel(), AiConfig.CONNECT_TIMEOUT, AiConfig.CHAT_TIMEOUT);
            }
            if (embeddingChanged) {
                EmbeddingModel nextOpenAiEmb = AiConfig.createOpenAiEmbeddingModel(
                        next.openaiBaseUrl(), next.openaiApiKey(), next.openaiEmbeddingModel(), AiConfig.EMBEDDING_TIMEOUT);
                EmbeddingModel nextOllamaEmb = AiConfig.createOllamaEmbeddingModel(
                        next.ollamaBaseUrl(), next.ollamaEmbeddingModel(), AiConfig.CONNECT_TIMEOUT, AiConfig.EMBEDDING_TIMEOUT);
                knowledgeService.refreshEmbeddingModels(
                        Optional.ofNullable(nextOpenAiEmb), Optional.ofNullable(nextOllamaEmb));
            }
        }
    }

    private RuntimeSettings toRuntimeSettings(AiRuntimeConfig row) {
        String effectiveKey = resolveStoredKey(row.getOpenaiApiKeyEnc());
        AiProperties.OpenAiConfig defaultOpenAi = aiProperties.getOpenai();
        AiProperties.OllamaConfig defaultOllama = aiProperties.getOllama();
        return new RuntimeSettings(
                firstNonBlank(row.getOpenaiBaseUrl(), defaultOpenAi.getBaseUrl()),
                effectiveKey,
                firstNonBlank(row.getOpenaiModel(), defaultOpenAi.getModel()),
                safeTrim(row.getOpenaiEmbeddingModel()),
                firstNonBlank(row.getOllamaBaseUrl(), defaultOllama.getBaseUrl()),
                firstNonBlank(row.getOllamaModel(), defaultOllama.getModel()),
                safeTrim(row.getOllamaEmbeddingModel()),
                row.getRateLimitPerMinute() != null && row.getRateLimitPerMinute() >= 1
                        ? row.getRateLimitPerMinute() : aiProperties.getRateLimitPerMinute(),
                row.getMemoryMaxMessages() != null && row.getMemoryMaxMessages() >= 2
                        ? row.getMemoryMaxMessages() : aiProperties.getMemoryMaxMessages(),
                row.getMemoryTtlMinutes() != null && row.getMemoryTtlMinutes() >= 5L
                        ? row.getMemoryTtlMinutes() : aiProperties.getMemoryTtlMinutes(),
                row.getUpdatedAt()
        );
    }

    private String resolveStoredKey(String encrypted) {
        if (encrypted == null) {
            return envDefaultOpenAiKey;
        }
        if (encrypted.isEmpty()) {
            return "";
        }
        return secretCipher != null ? secretCipher.decrypt(encrypted) : encrypted.trim();
    }

    private String encryptApiKey(String plain) {
        return secretCipher != null ? secretCipher.encrypt(plain) : plain;
    }

    private String maskApiKey(String plain) {
        if (secretCipher != null) {
            return secretCipher.mask(plain);
        }
        String trimmed = safeTrim(plain);
        if (trimmed.isEmpty()) return "";
        if (trimmed.length() <= 8) return "****";
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    private String validateHttpUrl(String raw, String label) {
        String trimmed = safeTrim(raw);
        if (trimmed.isEmpty() || containsControlChar(trimmed) || trimmed.chars().anyMatch(Character::isWhitespace)) {
            throw new BusinessException(400, label + "格式无效，须为合法的 http 或 https 地址");
        }
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                throw new BusinessException(400, label + "仅支持 http 或 https 协议");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BusinessException(400, label + "缺少有效主机名");
            }
            if (uri.getUserInfo() != null) {
                throw new BusinessException(400, label + "不允许内嵌账号密码");
            }
            return trimmed.replaceAll("/+$", "");
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(400, label + "格式无效，请检查地址拼写");
        }
    }

    private String validateTextField(String raw, String label, boolean required) {
        String trimmed = safeTrim(raw);
        if (required && trimmed.isEmpty()) {
            throw new BusinessException(400, label + "不能为空");
        }
        if (containsControlChar(trimmed)) {
            throw new BusinessException(400, label + "包含非法控制字符");
        }
        return trimmed;
    }

    private boolean containsControlChar(String text) {
        return text != null && text.chars().anyMatch(ch -> ch < 0x20 || ch == 0x7F);
    }

    private String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private String firstNonBlank(String value, String fallback) {
        String trimmed = safeTrim(value);
        return trimmed.isEmpty() ? safeTrim(fallback) : trimmed;
    }

    /**
     * 切换 AI 提供方：在短事务内记录审计日志并注册 afterCommit 原子 CAS 发布；
     * 真实请求中事务提交后立即拿到 CAS 真实结果，并发冲突时返回远端权威引擎与 CONFLICT 状态，避免后台误报切换成功。
     */
    @Override
    public AiAdminConfigVO switchProvider(String provider) {
        if (!isValidProvider(provider)) {
            throw new BusinessException(400, "不支持的模型提供方，仅允许 openai 或 ollama");
        }
        String normalized = provider.trim().toLowerCase();
        ProviderSnapshot snapshot = readProviderSnapshot();
        Long operatorId = userService.getCurrentUser().getId();
        AtomicReference<PublishResult> outcomeRef = new AtomicReference<>();

        Runnable txWork = () -> {
            auditLogMapper.insertAiActionLog(operatorId, "SWITCH_PROVIDER", snapshot.provider() + " -> " + normalized);
            redisUtils.afterCommit(() -> outcomeRef.set(publishProviderCas(normalized, snapshot.provider(), snapshot.version())));
        };
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> txWork.run());
        } else {
            txWork.run();
        }

        PublishResult outcome = outcomeRef.get();
        if (outcome == null) {
            return adminConfig(normalized, "APPLIED");
        }
        if ("CONFLICT".equals(outcome.syncStatus())) {
            try {
                auditLogMapper.insertAiActionLog(operatorId, "SWITCH_PROVIDER_CONFLICT",
                        "requested=" + normalized + ", active=" + outcome.authoritativeProvider());
            } catch (Exception ex) {
                log.warn("补充记录引擎切换冲突审计失败: {}", ex.getMessage());
            }
        }
        return adminConfig(outcome.authoritativeProvider(), outcome.syncStatus());
    }

    /**
     * 两阶段知识库重建：先在数据库事务外完成耗时索引构建，再在短事务中写入审计日志并注册 afterCommit 发布；
     * 如实回传 published/status，若旧构建在发布前被更新任务超越，返回 SUPERSEDED 并补充审计说明，避免后台误报生效。
     */
    @Override
    public AiRagRebuildVO rebuildKnowledge() {
        Long operatorId = userService.getCurrentUser().getId();
        String activeProvider = getActiveProvider();
        AiKnowledgeService.PreparedIndex prepared = knowledgeService.prepareRebuild(activeProvider);
        AiRagRebuildVO summary = prepared.summary();
        String detail = "provider=" + activeProvider
                + ", mode=" + summary.getRagMode()
                + ", docs=" + summary.getDocumentCount()
                + ", articles=" + summary.getArticleCount();

        AtomicBoolean publishExecuted = new AtomicBoolean(false);
        AtomicBoolean published = new AtomicBoolean(true);
        Runnable auditAndPublish = () -> {
            auditLogMapper.insertAiActionLog(operatorId, "REBUILD_RAG", detail);
            redisUtils.afterCommit(() -> {
                publishExecuted.set(true);
                published.set(prepared.publish());
            });
        };
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> auditAndPublish.run());
        } else {
            auditAndPublish.run();
        }

        if (publishExecuted.get() && !published.get()) {
            summary.setPublished(false);
            summary.setStatus("SUPERSEDED");
            try {
                auditLogMapper.insertAiActionLog(operatorId, "REBUILD_RAG_SUPERSEDED", detail);
            } catch (Exception ex) {
                log.warn("补充记录知识库过期跳过审计失败: {}", ex.getMessage());
            }
        }
        return summary;
    }

    private boolean isValidProvider(String value) {
        if (value == null) {
            return false;
        }
        String lower = value.trim().toLowerCase();
        return PROVIDER_OPENAI.equals(lower) || PROVIDER_OLLAMA.equals(lower);
    }

    private String normalizeProvider(String value, String defaultValue) {
        return isValidProvider(value) ? value.trim().toLowerCase() : defaultValue;
    }

}
