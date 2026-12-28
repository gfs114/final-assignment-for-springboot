package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.dto.CompareVerdictRequestDTO;
import com.example.backend.dto.UpgradeCheckRequestDTO;
import com.example.backend.service.DeviceDecisionService;
import com.example.backend.vo.UpgradeCheckVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 前台对比决策与换机体检接口：提供对比场景流式裁决、跨代换机量化体检及 AI 换机诊断流。
 */
@RestController
@RequestMapping("/api/devices")
@RequiredArgsConstructor
public class DeviceDecisionController {

    private final DeviceDecisionService deviceDecisionService;

    @PostMapping(value = "/compare/verdict", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamCompareVerdict(@Valid @RequestBody CompareVerdictRequestDTO request, HttpServletRequest httpRequest) {
        return deviceDecisionService.streamCompareVerdict(request, httpRequest.getRemoteAddr());
    }

    @PostMapping("/upgrade-check")
    public JsonResult<UpgradeCheckVO> evaluateUpgrade(@Valid @RequestBody UpgradeCheckRequestDTO request) {
        return JsonResult.success("体检完成", deviceDecisionService.evaluateUpgrade(request));
    }

    @PostMapping(value = "/upgrade-check/verdict", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamUpgradeVerdict(@Valid @RequestBody UpgradeCheckRequestDTO request, HttpServletRequest httpRequest) {
        return deviceDecisionService.streamUpgradeVerdict(request, httpRequest.getRemoteAddr());
    }

}
