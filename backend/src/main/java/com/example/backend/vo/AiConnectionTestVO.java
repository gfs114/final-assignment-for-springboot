package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 管理后台 AI 引擎连通性检测结果视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiConnectionTestVO {

    private String provider;
    private boolean reachable;
    private boolean modelReady;
    private long latencyMs;
    private String message;

}
