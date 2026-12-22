package com.example.backend.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 用户页仅返回本人的工单，审核人员和提交人编号只在后台展示。 */
@Data
public class CorrectionVO {
    private Long id;
    private Long deviceId;
    private String deviceName;
    private Long userId;
    private String fieldKey;
    private String oldValue;
    private String newValue;
    private String evidence;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long operatorId;
    private String reason;
    private Long logId;
}
