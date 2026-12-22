package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.dto.AiChatRequestDTO;
import com.example.backend.service.AiChatService;
import com.example.backend.service.AiProviderService;
import com.example.backend.vo.AiStatusVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 前台全站 AI 助手接口：状态查询公开可读，流式导购对话与会话记忆清空须登录（携带有效 JWT）后调用。
 */
@Validated
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiChatController {

    private final AiChatService aiChatService;
    private final AiProviderService aiProviderService;

    @GetMapping("/status")
    public JsonResult<AiStatusVO> getStatus() {
        return JsonResult.success("查询成功", aiProviderService.getPublicStatus());
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(@Valid @RequestBody AiChatRequestDTO request, HttpServletRequest httpRequest) {
        return aiChatService.streamChat(request, httpRequest.getRemoteAddr());
    }

    @DeleteMapping("/conversations/{conversationId}")
    public JsonResult<Void> clearConversation(
            @PathVariable @Pattern(regexp = "^[a-zA-Z0-9_-]{8,64}$", message = "会话标识格式无效") String conversationId,
            @RequestParam(required = false) @Pattern(regexp = "^[a-zA-Z0-9_-]{8,64}$", message = "访客标识格式无效") String visitorId,
            HttpServletRequest httpRequest) {
        aiChatService.clearConversation(conversationId, visitorId, httpRequest.getRemoteAddr());
        return JsonResult.success("会话记忆已清空");
    }

}
