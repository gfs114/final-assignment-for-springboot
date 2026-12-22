package com.example.backend.service.ai;

import com.example.backend.vo.AiDeviceCardVO;
import com.example.backend.vo.AiPendingActionVO;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 单次 AI 对话的工具执行上下文：携带服务端认证后的只读 userId 快照，并汇总本轮涉及的真实设备卡片与待确认操作卡片。
 */
public class AiToolContext {

    public enum ActionRecordStatus {
        ADDED,
        DUPLICATE,
        LIMIT_EXCEEDED
    }

    private static final int MAX_CARDS = 6;
    private static final int MAX_ACTIONS = 3;

    private final Long currentUserId;
    private final String activeProvider;
    private final Map<Long, AiDeviceCardVO> cardsById = new LinkedHashMap<>();
    private final Map<String, AiPendingActionVO> actionsByDedupKey = new LinkedHashMap<>();

    public AiToolContext(Long currentUserId) {
        this(currentUserId, null);
    }

    public AiToolContext(Long currentUserId, String activeProvider) {
        this.currentUserId = currentUserId;
        this.activeProvider = activeProvider;
    }

    public Long currentUserId() {
        return currentUserId;
    }

    public String activeProvider() {
        return activeProvider;
    }

    public boolean isAuthenticated() {
        return currentUserId != null;
    }

    public void recordCard(AiDeviceCardVO card) {
        if (card == null || card.getId() == null) {
            return;
        }
        if (cardsById.size() < MAX_CARDS || cardsById.containsKey(card.getId())) {
            cardsById.putIfAbsent(card.getId(), card);
        }
    }

    public ActionRecordStatus recordActionWithStatus(String dedupKey, AiPendingActionVO action) {
        if (action == null || dedupKey == null || actionsByDedupKey.containsKey(dedupKey)) {
            return ActionRecordStatus.DUPLICATE;
        }
        if (actionsByDedupKey.size() >= MAX_ACTIONS) {
            return ActionRecordStatus.LIMIT_EXCEEDED;
        }
        actionsByDedupKey.put(dedupKey, action);
        return ActionRecordStatus.ADDED;
    }

    public boolean recordAction(String dedupKey, AiPendingActionVO action) {
        return recordActionWithStatus(dedupKey, action) == ActionRecordStatus.ADDED;
    }

    public List<AiDeviceCardVO> getCards() {
        return new ArrayList<>(cardsById.values());
    }

    public List<AiPendingActionVO> getPendingActions() {
        return new ArrayList<>(actionsByDedupKey.values());
    }

}
