package com.example.backend.service;

import com.example.backend.dto.CompareVerdictRequestDTO;
import com.example.backend.dto.UpgradeCheckRequestDTO;
import com.example.backend.vo.CompareRuleVerdictVO;
import com.example.backend.vo.UpgradeCheckVO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 设备对比决策与跨代换机体检服务，结合确定性规则评分引擎、芯片跨代穿透与流式 AI 裁决。
 */
public interface DeviceDecisionService {

    CompareRuleVerdictVO evaluateCompareRule(CompareVerdictRequestDTO request);

    SseEmitter streamCompareVerdict(CompareVerdictRequestDTO request, String clientIp);

    UpgradeCheckVO evaluateUpgrade(UpgradeCheckRequestDTO request);

    SseEmitter streamUpgradeVerdict(UpgradeCheckRequestDTO request, String clientIp);

}
