package com.example.backend.util;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Redis 缓存、目录版本标记、事务提交后回调与 ZSet 热度榜操作工具类。 */
@Component
@lombok.extern.slf4j.Slf4j
@RequiredArgsConstructor
public class RedisUtils {

    private final RedisTemplate<String, Object> redisTemplate;

    private static final String CATALOG_REVISION = "catalog:cache:revision";
    // 校验与写入同一条脚本执行，避免清缓存刚好发生在校验之后、两个详情键写完之前。
    private static final RedisScript<Long> FILL_CATALOG = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            for i = 2, #KEYS do
                redis.call('SET', KEYS[i], ARGV[2], 'EX', ARGV[3])
            end
            return 1
            """, Long.class);

    /** 在查询 MySQL 之前取得共享标记。Redis 重启或标记被淘汰时使用新值，旧请求不能写回。 */
    public String catalogRevision() {
        try {
            Object revision = get(CATALOG_REVISION);
            if (revision instanceof String current) {
                return current;
            }
            String initial = UUID.randomUUID().toString();
            if (Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(CATALOG_REVISION, initial))) {
                return initial;
            }
            return (String) get(CATALOG_REVISION);
        } catch (RuntimeException ex) {
            log.warn("获取设备缓存标记失败，跳过回填: {}", ex.getMessage());
            return null;
        }
    }

    /** 在提交后的首个删除操作之前更换标记，阻止其他实例把旧查询结果重新写入。 */
    public void invalidateCatalogRevision() {
        try {
            set(CATALOG_REVISION, UUID.randomUUID().toString());
        } catch (RuntimeException ex) {
            log.warn("更新设备缓存标记失败，仍尝试清理缓存: {}", ex.getMessage());
        }
    }

    public boolean fillCatalog(String revision, Object value, int ttlSeconds, String... keys) {
        if (revision == null || keys.length == 0) {
            return false;
        }
        List<String> scriptKeys = new ArrayList<>();
        scriptKeys.add(CATALOG_REVISION);
        Collections.addAll(scriptKeys, keys);
        return Long.valueOf(1L).equals(execute(FILL_CATALOG, scriptKeys, revision, value, ttlSeconds));
    }

    // 写事务提交后再清理缓存，避免回滚或并发读请求提前填入旧值。
    public void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    // 复用当前模板的键值序列化规则，保证脚本比较的值与普通读写一致。
    public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
        return redisTemplate.execute(script, keys, args);
    }

    public Object get(String key) {
        return redisTemplate.opsForValue().get(key);
    }

    public void set(String key, Object value) {
        redisTemplate.opsForValue().set(key, value);
    }

    public void set(String key, Object value, long timeout, TimeUnit unit) {
        redisTemplate.opsForValue().set(key, value, timeout, unit);
    }

    public void delete(String key) {
        redisTemplate.delete(key);
    }

    public void delete(Collection<String> keys) {
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    /** 使用游标分批扫描，按键去重，避免重复统计同一缓存项。 */
    public Set<String> scanKeys(String pattern) {
        Set<String> result = redisTemplate.execute((RedisCallback<Set<String>>) connection -> {
            Set<String> keys = new LinkedHashSet<>();
            ScanOptions options = ScanOptions.scanOptions().match(pattern).count(200).build();
            try (Cursor<byte[]> cursor = connection.keyCommands().scan(options)) {
                while (cursor.hasNext()) {
                    keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                }
            }
            return keys;
        });
        return result != null ? result : Collections.emptySet();
    }

    public long deleteByPattern(String pattern) {
        Set<String> keys = scanKeys(pattern);
        if (keys.isEmpty()) {
            return 0L;
        }
        Long deleted = redisTemplate.delete(keys);
        return deleted != null ? deleted : 0L;
    }

    public long countByPattern(String pattern) {
        return scanKeys(pattern).size();
    }

    public Double zIncrBy(String key, String member, double delta) {
        return redisTemplate.opsForZSet().incrementScore(key, member, delta);
    }

    public Double zScore(String key, String member) {
        return redisTemplate.opsForZSet().score(key, member);
    }

    public List<String> zReverseRange(String key, long start, long end) {
        Set<Object> members = redisTemplate.opsForZSet().reverseRange(key, start, end);
        if (members == null || members.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> list = new ArrayList<>(members.size());
        for (Object item : members) {
            if (item != null) {
                list.add(item.toString());
            }
        }
        return list;
    }

    /** 按分值降序返回成员与分值映射，供后台真实热度榜读取精确热度分。 */
    public Map<String, Double> zReverseRangeWithScores(String key, long start, long end) {
        Set<ZSetOperations.TypedTuple<Object>> tuples =
                redisTemplate.opsForZSet().reverseRangeWithScores(key, start, end);
        if (tuples == null || tuples.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Double> result = new LinkedHashMap<>(tuples.size());
        for (ZSetOperations.TypedTuple<Object> tuple : tuples) {
            if (tuple != null && tuple.getValue() != null && tuple.getScore() != null) {
                result.put(tuple.getValue().toString(), tuple.getScore());
            }
        }
        return result;
    }

    public void zRemove(String key, Object... members) {
        if (members != null && members.length > 0) {
            redisTemplate.opsForZSet().remove(key, members);
        }
    }

}
