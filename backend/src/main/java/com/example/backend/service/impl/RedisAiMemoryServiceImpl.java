package com.example.backend.service.impl;

import com.example.backend.config.AiProperties;
import com.example.backend.exception.BusinessException;
import com.example.backend.model.AiMemoryMessage;
import com.example.backend.service.AiMemoryService;
import com.example.backend.service.AiProviderService;
import com.example.backend.util.RedisUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Redis 多轮对话记忆实现：按引擎与归属隔离键（ai:memory:{provider}:{ownerKey}:{conversationId}），
 * 滑动截断保留最近 N 条消息；Redis 不可用时降级为空历史，不阻塞前台对话。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisAiMemoryServiceImpl implements AiMemoryService {

    private static final String MEMORY_PREFIX = "ai:memory:";
    private static final String TURN_PREFIX = "ai:turn:";

    // 版本有效期覆盖 SSE 超时时间。清空时同时删除版本和历史，阻止旧流重新写回。
    private static final RedisScript<String> BEGIN = RedisScript.of("""
            local version = redis.call('GET', KEYS[1]) or ARGV[1]
            redis.call('SET', KEYS[1], version, 'EX', 300)
            return version
            """, String.class);
    private static final RedisScript<Long> SAVE = RedisScript.of("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return -1 end
            local previous = redis.call('GET', KEYS[1]) or ARGV[4]
            if previous ~= ARGV[2] then return 0 end
            redis.call('SET', KEYS[1], ARGV[3], 'EX', ARGV[5])
            return 1
            """, Long.class);

    private final RedisUtils redisUtils;
    private final AiProperties aiProperties;

    @Override
    public String beginTurn(String ownerKey, String conversationId) {
        return beginTurn(null, ownerKey, conversationId);
    }

    @Override
    public String beginTurn(String provider, String ownerKey, String conversationId) {
        String key = versionKey(provider, ownerKey, conversationId);
        String token = UUID.randomUUID().toString();
        try {
            return redisUtils.execute(BEGIN, List.of(key), token);
        } catch (Exception ex) {
            log.warn("无法获取会话版本，本轮不保存记忆");
            return null;
        }
    }

    @Override
    public boolean isTurnActive(String provider, String ownerKey, String conversationId, String generation) {
        if (generation == null) {
            return true;
        }
        try {
            Object current = redisUtils.get(versionKey(provider, ownerKey, conversationId));
            return generation.equals(current);
        } catch (Exception ex) {
            // Redis 临时不可用时不阻断当前回答，沿用降级策略。
            return true;
        }
    }

    @Override
    public List<AiMemoryMessage> loadHistory(String ownerKey, String conversationId) {
        return loadHistory(null, ownerKey, conversationId);
    }

    @Override
    public List<AiMemoryMessage> loadHistory(String provider, String ownerKey, String conversationId) {
        if (ownerKey == null || ownerKey.isBlank() || conversationId == null || conversationId.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return messages(redisUtils.get(buildKey(provider, ownerKey, conversationId)));
        } catch (Exception ex) {
            log.warn("读取 AI 对话记忆失败，降级为单轮问答: {}", ex.getMessage());
        }
        return Collections.emptyList();
    }

    private List<AiMemoryMessage> messages(Object raw) {
        List<AiMemoryMessage> result = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof AiMemoryMessage msg && msg.getRole() != null && msg.getContent() != null) {
                    result.add(msg);
                }
            }
        }
        return result;
    }

    @Override
    public void appendTurn(String ownerKey, String conversationId, String generation, String userMessage, String assistantMessage) {
        appendTurn(null, ownerKey, conversationId, generation, userMessage, assistantMessage);
    }

    @Override
    public void appendTurn(String provider, String ownerKey, String conversationId, String generation,
                           String userMessage, String assistantMessage) {
        if (generation == null || userMessage == null || assistantMessage == null) return;
        String key = buildKey(provider, ownerKey, conversationId);
        List<String> keys = List.of(key, versionKey(provider, ownerKey, conversationId));
        int maxMessages = Math.max(2, aiProperties.getMemoryMaxMessages());
        int seconds = Math.toIntExact(Math.max(5L, aiProperties.getMemoryTtlMinutes()) * 60L);
        try {
            // 对比读取时的原值。若其他同会话请求已提交，重新合并，避免后写丢失前一轮。
            for (int attempt = 0; attempt < 8; attempt++) {
                Object raw = redisUtils.get(key);
                List<AiMemoryMessage> history = messages(raw);
                long now = System.currentTimeMillis();
                history.add(new AiMemoryMessage("user", userMessage.trim(), now));
                history.add(new AiMemoryMessage("assistant", assistantMessage.trim(), now));
                if (history.size() > maxMessages) {
                    history = new ArrayList<>(history.subList(history.size() - maxMessages, history.size()));
                }
                Long result = redisUtils.execute(SAVE, keys, generation, raw == null ? "missing" : raw,
                        history, "missing", seconds);
                if (!Long.valueOf(0).equals(result)) return;
            }
            log.warn("会话并发写入冲突，本轮记忆未保存");
        } catch (Exception ex) {
            log.warn("写入 AI 对话记忆失败: {}", ex.getMessage());
        }
    }

    @Override
    public void clear(String ownerKey, String conversationId) {
        if (ownerKey == null || ownerKey.isBlank() || conversationId == null || conversationId.isBlank()) {
            return;
        }
        // 同时清理未分引擎键与各引擎隔离键，保证用户清空对话时彻底清除所有历史。
        List<String> keys = List.of(
                buildKey(null, ownerKey, conversationId),
                versionKey(null, ownerKey, conversationId),
                buildKey(AiProviderService.PROVIDER_OPENAI, ownerKey, conversationId),
                versionKey(AiProviderService.PROVIDER_OPENAI, ownerKey, conversationId),
                buildKey(AiProviderService.PROVIDER_OLLAMA, ownerKey, conversationId),
                versionKey(AiProviderService.PROVIDER_OLLAMA, ownerKey, conversationId)
        );
        try {
            redisUtils.delete(keys);
        } catch (Exception ex) {
            throw new BusinessException(503, "会话记忆清理失败，请稍后重试");
        }
    }

    private String scopeSegment(String provider, String ownerKey, String conversationId) {
        if (provider != null && !provider.isBlank()) {
            return provider.trim().toLowerCase() + ":" + ownerKey + ":" + conversationId;
        }
        return ownerKey + ":" + conversationId;
    }

    private String versionKey(String provider, String ownerKey, String conversationId) {
        return TURN_PREFIX + scopeSegment(provider, ownerKey, conversationId);
    }

    private String buildKey(String provider, String ownerKey, String conversationId) {
        return MEMORY_PREFIX + scopeSegment(provider, ownerKey, conversationId);
    }

}
