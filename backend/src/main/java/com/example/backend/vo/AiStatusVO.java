package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 前台 AI 助手运行状态（仅暴露非敏感运行摘要）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiStatusVO {

    private String activeProvider;
    private boolean providerReady;
    private String modelName;
    private String ragMode;

}
