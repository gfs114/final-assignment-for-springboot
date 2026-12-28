package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 管理端操作审计日志列表项视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminLogVO {

    private Long id;
    private Long operatorId;
    private String operatorUsername;
    private String operatorNickname;
    private String targetType;
    private Long targetId;
    private String targetSummary;
    private String action;
    private String reason;
    private LocalDateTime createdAt;

}
