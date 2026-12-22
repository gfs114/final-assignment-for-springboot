package com.example.backend.service;

import com.example.backend.model.AiMemoryMessage;

import java.util.List;

/** 基于 Redis 的多轮 AI 对话记忆服务，按会话归属隔离并维护滑动窗口。 */
public interface AiMemoryService {

    /** 在流式任务排队前取得会话版本，清空后该版本不能再写入。 */
    String beginTurn(String ownerKey, String conversationId);

    /** 按生效引擎隔离会话版本，防止切换本地/在线引擎后交叉复用上下文。 */
    default String beginTurn(String provider, String ownerKey, String conversationId) {
        return beginTurn(ownerKey, conversationId);
    }

    /** 校验排队期间该会话是否已被清空或重置，避免过期任务继续执行并重建旧记忆。 */
    default boolean isTurnActive(String provider, String ownerKey, String conversationId, String generation) {
        return true;
    }

    List<AiMemoryMessage> loadHistory(String ownerKey, String conversationId);

    default List<AiMemoryMessage> loadHistory(String provider, String ownerKey, String conversationId) {
        return loadHistory(ownerKey, conversationId);
    }

    void appendTurn(String ownerKey, String conversationId, String generation, String userMessage, String assistantMessage);

    default void appendTurn(String provider, String ownerKey, String conversationId, String generation,
                            String userMessage, String assistantMessage) {
        appendTurn(ownerKey, conversationId, generation, userMessage, assistantMessage);
    }

    void clear(String ownerKey, String conversationId);

}
