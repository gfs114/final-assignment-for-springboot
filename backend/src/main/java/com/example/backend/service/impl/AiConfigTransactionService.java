package com.example.backend.service.impl;

import com.example.backend.entity.AiRuntimeConfig;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.AiAuditLogMapper;
import com.example.backend.mapper.AiRuntimeConfigMapper;
import com.example.backend.util.RedisUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.function.Function;

/** 单独的 Spring Bean 承担短事务，外层服务在提交后读取引擎和索引的实际发布结果。 */
@Service
@RequiredArgsConstructor
public class AiConfigTransactionService {
    private final AiRuntimeConfigMapper configs;
    private final AiAuditLogMapper logs;
    private final RedisUtils redis;

    public record Change(AiRuntimeConfig row, String audit, Runnable publish) {}

    /** 只在锁定的配置上解析密钥保留策略，旧表单不得覆盖其他管理员已提交的修改。 */
    @Transactional(rollbackFor = Exception.class)
    public void save(Long expected, Long operator, Function<AiRuntimeConfig, Change> prepare) {
        AiRuntimeConfig current = configs.selectSingletonForUpdate();
        long version = current == null ? 0L : current.getVersion();
        if (expected == null || version != expected) throw conflict();
        Change change = prepare.apply(current);
        int affected;
        try {
            affected = current == null ? configs.insert(change.row()) : configs.updateById(change.row());
        } catch (DuplicateKeyException ex) {
            // 首次保存时尚无单例行，另一实例可能已先插入。
            throw conflict();
        }
        if (affected != 1) throw conflict();
        auditAndPublish(operator, "UPDATE_CONFIG", change.audit(), change.publish());
    }

    @Transactional(rollbackFor = Exception.class)
    public void auditAndPublish(Long operator, String action, String reason, Runnable publish) {
        logs.insertAiActionLog(operator, action, reason);
        redis.afterCommit(publish);
    }

    private BusinessException conflict() {
        return new BusinessException(409, "AI 配置已变化，已保留草稿，请核对最新配置后重试");
    }
}
