package com.example.backend.service;

import com.example.backend.dto.AiChatRequestDTO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 前台全站 AI 对话编排服务。 */
public interface AiChatService {

    SseEmitter streamChat(AiChatRequestDTO request, String clientIp);

    void clearConversation(String conversationId, String visitorId, String clientIp);

}
