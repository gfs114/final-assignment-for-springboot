package com.example.backend.service.impl;

import com.example.backend.config.AiConfig;
import com.example.backend.config.AiProperties;
import com.example.backend.dto.AiConfigUpdateDTO;
import com.example.backend.dto.AiConnectionTestDTO;
import com.example.backend.dto.AiModelListRequestDTO;
import com.example.backend.entity.AiRuntimeConfig;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.AiAuditLogMapper;
import com.example.backend.mapper.AiRuntimeConfigMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.UserService;
import com.example.backend.service.ai.AnthropicMessagesChatModel;
import com.example.backend.service.ai.OpenAiResponsesChatModel;
import com.example.backend.util.AiSecretCipher;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.AiAdminConfigVO;
import com.example.backend.vo.AiAuditLogVO;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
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
            String openaiApiProtocol,
            String openaiApiKey,
            String openaiModel,
            String openaiEmbeddingModel,
            String ollamaBaseUrl,
            String ollamaModel,
            String ollamaEmbeddingModel,
            int rateLimitPerMinute,
            int memoryMaxMessages,
            long memoryTtlMinutes,
            LocalDateTime updatedAt,
            long version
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
    private final AiConfigTransactionService transactions;
    private final AiRuntimeConfigMapper runtimeConfigMapper;
    private final AiSecretCipher secretCipher;
    private final String envDefaultOpenAiBase;
    private final String envDefaultOpenAiKey;
    private final Object configLock = new Object();

    private volatile ChatModel openAiChatModel;
    private volatile ChatModel ollamaChatModel;
    private volatile LocalDateTime configUpdatedAt;
    private volatile long runtimeVersion;
    private final AtomicLong nextVersionCheck = new AtomicLong();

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
                openAiChatModel, ollamaChatModel, new AiConfigTransactionService(null, auditLogMapper, redisUtils),
                null, null);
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
            AiConfigTransactionService transactions,
            AiRuntimeConfigMapper runtimeConfigMapper,
            AiSecretCipher secretCipher) {
        this.aiProperties = aiProperties;
        this.redisUtils = redisUtils;
        this.knowledgeService = knowledgeService;
        this.userService = userService;
        this.auditLogMapper = auditLogMapper;
        this.openAiChatModel = openAiChatModel;
        this.ollamaChatModel = ollamaChatModel;
        this.transactions = transactions;
        this.runtimeConfigMapper = runtimeConfigMapper;
        this.secretCipher = secretCipher;
        this.envDefaultOpenAiBase = aiProperties.getOpenai() == null ? "" : safeTrim(aiProperties.getOpenai().getBaseUrl());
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

    // 对话请求按需检查其他节点的提交，管理操作立即检查。事务内不能把未提交的行发布到内存。
    private void refreshRuntimeConfig(boolean immediate) {
        if (runtimeConfigMapper == null || TransactionSynchronizationManager.isActualTransactionActive()) return;
        if (!immediate) {
            long now = System.nanoTime();
            long deadline = nextVersionCheck.get();
            if (deadline != 0 && now - deadline < 0) return;
            if (!nextVersionCheck.compareAndSet(deadline, now + TimeUnit.SECONDS.toNanos(2))) return;
        }
        try {
            AiRuntimeConfig newer = runtimeConfigMapper.selectNewerThan(runtimeVersion);
            if (newer != null) applyRuntimeSettings(toRuntimeSettings(newer));
        } catch (Exception ex) {
            log.warn("读取 AI 运行配置失败，继续使用本机版本 {}", runtimeVersion);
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
        refreshRuntimeConfig(false);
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
        refreshRuntimeConfig(true);
        PublishResult state = currentProviderState();
        return adminConfig(state.authoritativeProvider(), state.syncStatus());
    }

    // 读取引擎可能触发 Redis 重试，同一把锁内取重试后的引擎和状态。
    private synchronized PublishResult currentProviderState() {
        String provider = getActiveProvider();
        return new PublishResult(provider, pendingWrite ? "PENDING_SYNC" : "SYNCED");
    }

    private AiAdminConfigVO adminConfig(String provider, String syncStatus) {
        RuntimeSettings snapshot = currentSettingsSnapshot();
        return buildAdminConfigVO(provider, snapshot, syncStatus);
    }

    private AiAdminConfigVO buildAdminConfigVO(String provider, RuntimeSettings settings, String syncStatus) {
        AiKnowledgeService.KnowledgeStatus ragStatus = knowledgeService.getStatusSnapshot(provider);
        return new AiAdminConfigVO(
                settings.version(), provider,
                settings.openaiConfigured(),
                maskApiKey(settings.openaiApiKey()),
                settings.openaiBaseUrl(),
                AiConfig.normalizeProtocol(settings.openaiApiProtocol()),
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
                    AiConfig.normalizeProtocol(openai.getApiProtocol()),
                    safeTrim(openai.getApiKey()),
                    safeTrim(openai.getModel()),
                    safeTrim(openai.getEmbeddingModel()),
                    safeTrim(ollama.getBaseUrl()),
                    safeTrim(ollama.getModel()),
                    safeTrim(ollama.getEmbeddingModel()),
                    aiProperties.getRateLimitPerMinute(),
                    aiProperties.getMemoryMaxMessages(),
                    aiProperties.getMemoryTtlMinutes(),
                    configUpdatedAt,
                    runtimeVersion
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
        String openaiApiProtocol = validateProtocol(dto.getOpenaiApiProtocol());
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

        transactions.save(dto.getConfigVersion(), operatorId, existing -> {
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
                // 以锁定行的地址为准，避免另一位管理员刚换过密钥时，旧表单把它带回原地址。
                nextKeyEnc = existing == null ? null : existing.getOpenaiApiKeyEnc();
                String previousBase = existing == null ? envDefaultOpenAiBase : existing.getOpenaiBaseUrl();
                if (nextKeyEnc == null) previousBase = firstNonBlank(previousBase, envDefaultOpenAiBase);
                effectivePlainKey = resolveStoredKey(nextKeyEnc, previousBase);
                if (!sameEndpoint(previousBase, openaiBaseUrl)) {
                    if (!effectivePlainKey.isBlank() || (nextKeyEnc != null && !nextKeyEnc.isBlank())) {
                        throw new BusinessException(400, "更换在线接口地址时，请重新填写 API Key 或勾选清空已保存密钥");
                    }
                    // 即使当前未配置密钥，也不能让新地址在下次启动时继承环境密钥。
                    nextKeyEnc = "";
                }
            }

            long nextVersion = dto.getConfigVersion() + 1L;
            AiRuntimeConfig row = existing != null ? existing : new AiRuntimeConfig();
            row.setId(AiRuntimeConfig.SINGLETON_ID);
            row.setOpenaiBaseUrl(openaiBaseUrl);
            row.setOpenaiApiProtocol(openaiApiProtocol);
            row.setOpenaiApiKeyEnc(nextKeyEnc);
            row.setOpenaiModel(openaiModel);
            row.setOpenaiEmbeddingModel(openaiEmbeddingModel);
            row.setOllamaBaseUrl(ollamaBaseUrl);
            row.setOllamaModel(ollamaModel);
            row.setOllamaEmbeddingModel(ollamaEmbeddingModel);
            row.setRateLimitPerMinute(rateLimit);
            row.setMemoryMaxMessages(memoryMax);
            row.setMemoryTtlMinutes(memoryTtl);
            row.setVersion(nextVersion);
            row.setUpdatedBy(operatorId);
            row.setUpdatedAt(now);

            // 审计日志仅记录脱敏摘要与密钥状态标识，绝不记录 API Key 明文或片段。
            String auditReason = String.format(
                    "openai=%s[%s](%s,emb=%s), apiKey=%s, ollama=%s(%s,emb=%s), rate=%d/m, mem=%d/%dm",
                    openaiBaseUrl, openaiApiProtocol, openaiModel, openaiEmbeddingModel, keyAuditState,
                    ollamaBaseUrl, ollamaModel, ollamaEmbeddingModel, rateLimit, memoryMax, memoryTtl);
            if (auditReason.length() > 500) {
                auditReason = auditReason.substring(0, 500);
            }

            RuntimeSettings nextSettings = new RuntimeSettings(
                    openaiBaseUrl,
                    openaiApiProtocol,
                    effectivePlainKey,
                    openaiModel,
                    openaiEmbeddingModel,
                    ollamaBaseUrl,
                    ollamaModel,
                    ollamaEmbeddingModel,
                    rateLimit,
                    memoryMax,
                    memoryTtl,
                    now,
                    nextVersion
            );
            nextRef.set(nextSettings);
            return new AiConfigTransactionService.Change(row, auditReason, () -> {
                applyRuntimeSettings(nextSettings);
                applied.set(true);
            });
        });

        PublishResult state = currentProviderState();
        return applied.get()
                ? adminConfig(state.authoritativeProvider(), state.syncStatus())
                : buildAdminConfigVO(state.authoritativeProvider(), nextRef.get(), state.syncStatus());
    }

    /** 探测指定（或当前生效）AI 引擎的网络连通性与模型可用状态，绝不泄漏 API Key。 */
    @Override
    public AiConnectionTestVO testConnection(String requestedProvider) {
        refreshRuntimeConfig(true);
        String provider;
        if (requestedProvider == null || requestedProvider.isBlank()) {
            provider = getActiveProvider();
        } else if (isValidProvider(requestedProvider)) {
            provider = requestedProvider.trim().toLowerCase(Locale.ROOT);
        } else {
            throw new BusinessException(400, "不支持的模型提供方，仅允许 openai 或 ollama");
        }
        RuntimeSettings snapshot = currentSettingsSnapshot();
        return PROVIDER_OLLAMA.equals(provider)
                ? probeOllamaConnection(snapshot)
                : probeOpenAiConnection(snapshot);
    }

    /**
     * 支持直接使用表单未保存草稿（地址、临时密钥、对话模型）探测连通性，
     * 严格遵守同源端点密钥隔离规则，绝不落库或污染线上生效配置。
     */
    @Override
    public AiConnectionTestVO testConnection(AiConnectionTestDTO dto) {
        if (dto == null) {
            return testConnection((String) null);
        }
        String rawBase = safeTrim(dto.getBaseUrl());
        String rawProtocol = safeTrim(dto.getApiProtocol());
        String rawKey = safeTrim(dto.getApiKey());
        String rawModel = safeTrim(dto.getModel());
        boolean hasDraftOverride = !rawBase.isEmpty() || !rawProtocol.isEmpty() || !rawKey.isEmpty()
                || !rawModel.isEmpty() || dto.isClearOpenaiApiKey();
        if (!hasDraftOverride) {
            return testConnection(dto.getProvider());
        }

        refreshRuntimeConfig(true);
        String provider;
        if (dto.getProvider() == null || dto.getProvider().isBlank()) {
            provider = getActiveProvider();
        } else if (isValidProvider(dto.getProvider())) {
            provider = dto.getProvider().trim().toLowerCase(Locale.ROOT);
        } else {
            throw new BusinessException(400, "不支持的模型提供方，仅允许 openai 或 ollama");
        }

        RuntimeSettings saved = currentSettingsSnapshot();
        if (PROVIDER_OLLAMA.equals(provider)) {
            String effectiveBase = rawBase.isEmpty()
                    ? saved.ollamaBaseUrl()
                    : validateHttpUrl(rawBase, "本地 Ollama 地址");
            String effectiveModel = rawModel.isEmpty()
                    ? saved.ollamaModel()
                    : validateTextField(rawModel, "本地 Ollama 对话模型", true);
            RuntimeSettings draft = new RuntimeSettings(
                    saved.openaiBaseUrl(), saved.openaiApiProtocol(), saved.openaiApiKey(), saved.openaiModel(), saved.openaiEmbeddingModel(),
                    effectiveBase, effectiveModel, saved.ollamaEmbeddingModel(),
                    saved.rateLimitPerMinute(), saved.memoryMaxMessages(), saved.memoryTtlMinutes(),
                    saved.updatedAt(), saved.version()
            );
            return probeOllamaConnection(draft);
        }

        String effectiveBase = rawBase.isEmpty()
                ? saved.openaiBaseUrl()
                : validateHttpUrl(rawBase, "在线接口地址");
        String effectiveProtocol = rawProtocol.isEmpty()
                ? saved.openaiApiProtocol()
                : validateProtocol(rawProtocol);
        String effectiveModel = rawModel.isEmpty()
                ? saved.openaiModel()
                : validateTextField(rawModel, "在线对话模型", true);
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
            if (!sameEndpoint(saved.openaiBaseUrl(), effectiveBase)) {
                throw new BusinessException(400, "使用其他在线接口测试连通性时，请填写该接口的 API Key");
            }
            effectiveKey = saved.openaiApiKey();
        }
        RuntimeSettings draft = new RuntimeSettings(
                effectiveBase, effectiveProtocol, effectiveKey, effectiveModel, saved.openaiEmbeddingModel(),
                saved.ollamaBaseUrl(), saved.ollamaModel(), saved.ollamaEmbeddingModel(),
                saved.rateLimitPerMinute(), saved.memoryMaxMessages(), saved.memoryTtlMinutes(),
                saved.updatedAt(), saved.version()
        );
        return probeOpenAiConnection(draft);
    }

    /** 查询最近若干条 AI 管理变更审计日志（默认 10 条，上限 50 条）。 */
    @Override
    public List<AiAuditLogVO> listAuditLogs(int limit) {
        int safeLimit = Math.min(50, Math.max(1, limit <= 0 ? 10 : limit));
        if (auditLogMapper == null) {
            return List.of();
        }
        List<AiAuditLogVO> rows = auditLogMapper.selectRecentAiActionLogs(safeLimit);
        return rows == null ? List.of() : rows;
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
        String protocol = AiConfig.normalizeProtocol(snapshot.openaiApiProtocol());
        long start = System.nanoTime();
        try {
            String modelsUrl = buildOnlineModelsUrl(snapshot.openaiBaseUrl());
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(modelsUrl))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .GET();
            applyOnlineAuthHeaders(reqBuilder, protocol, snapshot.openaiApiKey());
            HttpResponse<String> response = probeClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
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
            // 部分纯 Responses / Anthropic 网关未开放 /v1/models，退回最小化协议端点探测验证鉴权与模型可用性。
            if (status == 404 && !AiConfig.PROTOCOL_CHAT.equals(protocol)) {
                return probeProtocolEndpointFallback(snapshot, protocol, start);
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

    private AiConnectionTestVO probeProtocolEndpointFallback(RuntimeSettings snapshot, String protocol, long startNanos) throws Exception {
        String endpoint = AiConfig.PROTOCOL_ANTHROPIC.equals(protocol)
                ? AnthropicMessagesChatModel.resolveEndpoint(snapshot.openaiBaseUrl())
                : OpenAiResponsesChatModel.resolveEndpoint(snapshot.openaiBaseUrl());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", snapshot.openaiModel());
        if (AiConfig.PROTOCOL_ANTHROPIC.equals(protocol)) {
            body.put("max_tokens", 8);
            body.put("messages", List.of(Map.of("role", "user", "content", "hi")));
        } else {
            body.put("max_output_tokens", 16);
            body.put("input", "hi");
        }
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8));
        applyOnlineAuthHeaders(reqBuilder, protocol, snapshot.openaiApiKey());
        HttpResponse<String> response = probeClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
        long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return new AiConnectionTestVO(PROVIDER_OPENAI, true, true, latencyMs,
                    "连接成功，" + protocol + " 协议接口与模型 " + snapshot.openaiModel() + " 可用");
        }
        if (status == 401 || status == 403) {
            return new AiConnectionTestVO(PROVIDER_OPENAI, true, false, latencyMs,
                    "接口可访问，但 API Key 鉴权失败（HTTP " + status + "）");
        }
        return new AiConnectionTestVO(PROVIDER_OPENAI, true, false, latencyMs,
                protocol + " 协议探测返回异常状态（HTTP " + status + "），请核对地址与模型名");
    }

    private void applyOnlineAuthHeaders(HttpRequest.Builder builder, String protocol, String apiKey) {
        if (AiConfig.PROTOCOL_ANTHROPIC.equals(protocol)) {
            builder.header("x-api-key", apiKey)
                    .header("anthropic-version", AnthropicMessagesChatModel.ANTHROPIC_VERSION);
        } else {
            builder.header("Authorization", "Bearer " + apiKey);
        }
    }

    private String buildOnlineModelsUrl(String baseUrl) {
        String normalizedBase = baseUrl.replaceAll("/+$", "");
        if (normalizedBase.endsWith("/chat/completions")) {
            normalizedBase = normalizedBase.substring(0, normalizedBase.length() - "/chat/completions".length());
        } else if (normalizedBase.endsWith("/responses")) {
            normalizedBase = normalizedBase.substring(0, normalizedBase.length() - "/responses".length());
        } else if (normalizedBase.endsWith("/messages")) {
            normalizedBase = normalizedBase.substring(0, normalizedBase.length() - "/messages".length());
        }
        return normalizedBase.endsWith("/v1")
                ? normalizedBase + "/models"
                : normalizedBase + "/v1/models";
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
        refreshRuntimeConfig(true);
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
            if (!sameEndpoint(saved.openaiBaseUrl(), effectiveBase)) {
                throw new BusinessException(400, "使用其他在线接口拉取模型时，请填写该接口的 API Key");
            }
            effectiveKey = saved.openaiApiKey();
        }
        String rawProtocol = safeTrim(dto.getApiProtocol());
        String effectiveProtocol = rawProtocol.isEmpty()
                ? saved.openaiApiProtocol()
                : validateProtocol(rawProtocol);
        if (effectiveKey.isBlank()) {
            throw new BusinessException(400, "请先填写或保存有效的在线 API Key");
        }
        return fetchOpenAiModels(effectiveBase, effectiveKey, effectiveProtocol);
    }

    private AiModelListVO fetchOpenAiModels(String baseUrl, String apiKey, String protocol) {
        long start = System.nanoTime();
        String modelsUrl = buildOnlineModelsUrl(baseUrl);
        try {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(modelsUrl))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .GET();
            applyOnlineAuthHeaders(reqBuilder, AiConfig.normalizeProtocol(protocol), apiKey);
            HttpResponse<String> response = probeClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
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
            // 行锁在提交时释放，提交回调可能乱序到达。过期回调不能覆盖新模型和密钥。
            if (next.version() <= runtimeVersion) return;
            RuntimeSettings prev = currentSettingsSnapshot();
            boolean openAiChatChanged = !Objects.equals(prev.openaiBaseUrl(), next.openaiBaseUrl())
                    || !Objects.equals(prev.openaiApiProtocol(), next.openaiApiProtocol())
                    || !Objects.equals(prev.openaiApiKey(), next.openaiApiKey())
                    || !Objects.equals(prev.openaiModel(), next.openaiModel());
            boolean ollamaChatChanged = !Objects.equals(prev.ollamaBaseUrl(), next.ollamaBaseUrl())
                    || !Objects.equals(prev.ollamaModel(), next.ollamaModel());
            boolean embeddingChanged = !Objects.equals(prev.openaiBaseUrl(), next.openaiBaseUrl())
                    || !Objects.equals(prev.openaiApiKey(), next.openaiApiKey())
                    || !Objects.equals(prev.openaiEmbeddingModel(), next.openaiEmbeddingModel())
                    || !Objects.equals(prev.ollamaBaseUrl(), next.ollamaBaseUrl())
                    || !Objects.equals(prev.ollamaEmbeddingModel(), next.ollamaEmbeddingModel());

            // 先构造新模型，避免构造失败后参数和实际使用的客户端不一致。
            ChatModel nextChat = openAiChatChanged ? AiConfig.createOnlineChatModel(
                    next.openaiApiProtocol(), next.openaiBaseUrl(), next.openaiApiKey(), next.openaiModel(), AiConfig.CHAT_TIMEOUT) : openAiChatModel;
            ChatModel nextLocal = ollamaChatChanged ? AiConfig.createOllamaChatModel(
                    next.ollamaBaseUrl(), next.ollamaModel(), AiConfig.CONNECT_TIMEOUT, AiConfig.CHAT_TIMEOUT) : ollamaChatModel;
            EmbeddingModel nextOpenAiEmb = embeddingChanged ? AiConfig.createOpenAiEmbeddingModel(
                    next.openaiBaseUrl(), next.openaiApiKey(), next.openaiEmbeddingModel(), AiConfig.EMBEDDING_TIMEOUT) : null;
            EmbeddingModel nextOllamaEmb = embeddingChanged ? AiConfig.createOllamaEmbeddingModel(
                    next.ollamaBaseUrl(), next.ollamaEmbeddingModel(), AiConfig.CONNECT_TIMEOUT, AiConfig.EMBEDDING_TIMEOUT) : null;

            aiProperties.getOpenai().setBaseUrl(next.openaiBaseUrl());
            aiProperties.getOpenai().setApiProtocol(AiConfig.normalizeProtocol(next.openaiApiProtocol()));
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

            this.openAiChatModel = nextChat;
            this.ollamaChatModel = nextLocal;
            if (embeddingChanged) {
                knowledgeService.refreshEmbeddingModels(Optional.ofNullable(nextOpenAiEmb), Optional.ofNullable(nextOllamaEmb));
            }
            runtimeVersion = next.version();
        }
    }

    private RuntimeSettings toRuntimeSettings(AiRuntimeConfig row) {
        AiProperties.OpenAiConfig defaultOpenAi = aiProperties.getOpenai();
        AiProperties.OllamaConfig defaultOllama = aiProperties.getOllama();
        String base = validateHttpUrl(firstNonBlank(row.getOpenaiBaseUrl(), envDefaultOpenAiBase), "在线接口地址");
        String protocol = AiConfig.normalizeProtocol(firstNonBlank(row.getOpenaiApiProtocol(), defaultOpenAi.getApiProtocol()));
        return new RuntimeSettings(
                base,
                protocol,
                resolveStoredKey(row.getOpenaiApiKeyEnc(), row.getOpenaiApiKeyEnc() == null ? base : row.getOpenaiBaseUrl()),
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
                row.getUpdatedAt(),
                row.getVersion() == null ? 1L : row.getVersion()
        );
    }

    private String resolveStoredKey(String encrypted, String base) {
        if (encrypted == null) {
            return sameEndpoint(envDefaultOpenAiBase, base) ? envDefaultOpenAiKey : "";
        }
        if (encrypted.isEmpty() || safeTrim(base).isEmpty()) {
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

    // 同一网关下的不同路径可能分属不同租户，只忽略主机大小写、默认端口和末尾斜杠。
    private boolean sameEndpoint(String left, String right) {
        if (safeTrim(left).isEmpty() || safeTrim(right).isEmpty()) return false;
        URI a = URI.create(validateHttpUrl(left, "原在线接口地址"));
        URI b = URI.create(validateHttpUrl(right, "在线接口地址"));
        return a.getScheme().equalsIgnoreCase(b.getScheme())
                && a.getHost().equalsIgnoreCase(b.getHost())
                && effectivePort(a) == effectivePort(b)
                && a.getRawPath().equals(b.getRawPath());
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() != -1) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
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
            if (uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getPort() > 65535 || uri.getPort() == 0) {
                throw new BusinessException(400, label + "不能包含查询参数、片段或无效端口");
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
        refreshRuntimeConfig(true);
        if (!isValidProvider(provider)) {
            throw new BusinessException(400, "不支持的模型提供方，仅允许 openai 或 ollama");
        }
        String normalized = provider.trim().toLowerCase();
        ProviderSnapshot snapshot = readProviderSnapshot();
        Long operatorId = userService.getCurrentUser().getId();
        AtomicReference<PublishResult> outcomeRef = new AtomicReference<>();

        transactions.auditAndPublish(operatorId, "SWITCH_PROVIDER", snapshot.provider() + " -> " + normalized,
                () -> outcomeRef.set(publishProviderCas(normalized, snapshot.provider(), snapshot.version())));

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
        refreshRuntimeConfig(true);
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
        transactions.auditAndPublish(operatorId, "REBUILD_RAG", detail, () -> {
            publishExecuted.set(true);
            published.set(prepared.publish());
        });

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

    private String validateProtocol(String raw) {
        String trimmed = safeTrim(raw);
        if (trimmed.isEmpty()) {
            return AiConfig.PROTOCOL_CHAT;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (AiConfig.PROTOCOL_CHAT.equals(lower)
                || AiConfig.PROTOCOL_RESPONSES.equals(lower)
                || AiConfig.PROTOCOL_ANTHROPIC.equals(lower)) {
            return lower;
        }
        throw new BusinessException(400, "在线接口协议仅支持 chat、responses 或 anthropic");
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
