package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * B-确认版待确认操作卡片：后端工具只核验并生成提案，前端由用户确认执行且支持一键撤销。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiPendingActionVO {

    private String actionId;
    private String actionType;
    private String title;
    private String reason;
    private boolean requiresLogin;
    private List<AiDeviceCardVO> devices;

}
