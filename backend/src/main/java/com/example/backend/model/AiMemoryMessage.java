package com.example.backend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 存入 Redis 的单条 AI 对话记忆，位于项目受信任包内，直接兼容现有 RedisConfig 的 Jackson 3 安全反序列化白名单。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiMemoryMessage {

    private String role;
    private String content;
    private long timestamp;

}
