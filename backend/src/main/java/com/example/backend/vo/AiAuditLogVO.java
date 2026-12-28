package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 管理端 AI 配置与知识库变更审计记录视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiAuditLogVO {

    private Long logId;
    private Long operatorId;
    private String operatorNickname;
    private String action;
    private String reason;
    private LocalDateTime createdAt;

}
