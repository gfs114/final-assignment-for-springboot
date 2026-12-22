package com.example.backend.service.ai;

import com.example.backend.config.AiProperties;
import com.example.backend.exception.BusinessException;
import com.example.backend.util.RedisUtils;
import org.springframework.data.redis.core.script.RedisScript;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/**
 * AI 对话每分钟滑动窗口限流器，防止异常高频请求耗尽在线模型额度。
 */
@Component
@RequiredArgsConstructor
public class AiRateLimiter {

    private static final long WINDOW_MS = 60_000L;

    // 以 Redis 时间为准，清理过期记录、判断额度和占用名额必须原子执行。
    private static final RedisScript<Long> ACQUIRE = RedisScript.of("""
            local t = redis.call('TIME')
            local now = t[1] * 1000 + math.floor(t[2] / 1000)
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - 60000)
            if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[1]) then return 0 end
            redis.call('ZADD', KEYS[1], now, ARGV[2])
            redis.call('PEXPIRE', KEYS[1], 60000)
            return 1
            """, Long.class);

    private final AiProperties aiProperties;
    private final RedisUtils redisUtils;
    private final Map<String, Deque<Long>> buckets = new HashMap<>();
    private long nextCleanup;

    public void checkAndAcquire(String clientKey) {
        int limit = Math.max(1, aiProperties.getRateLimitPerMinute());
        boolean allowed;
        try {
            Long result = redisUtils.execute(ACQUIRE, List.of("ai:rate:" + clientKey), limit, UUID.randomUUID().toString());
            allowed = Long.valueOf(1).equals(result);
        } catch (DataAccessException ex) {
            allowed = acquireLocally(clientKey, limit);
        }
        if (!allowed) throw new BusinessException(429, "提问过于频繁，请稍后再试");
    }

    // Redis 不可用时仅在本实例限流，定期回收闲置窗口，并限制降级期间的总容量。
    private synchronized boolean acquireLocally(String key, int limit) {
        long now = System.currentTimeMillis();
        if (now >= nextCleanup) {
            buckets.values().removeIf(times -> times.getLast() <= now - WINDOW_MS);
            nextCleanup = now + WINDOW_MS;
        }
        if (buckets.size() >= 10000 && !buckets.containsKey(key)) return false;
        Deque<Long> times = buckets.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        while (!times.isEmpty() && times.getFirst() <= now - WINDOW_MS) times.removeFirst();
        if (times.size() >= limit) return false;
        times.addLast(now);
        return true;
    }
}
