package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 管理端操作日志顶部概览统计与可选筛选维度视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminLogSummaryVO {

    private long totalCount;
    private long todayCount;
    private long activeOperatorCount;
    private List<ModuleCount> moduleCounts;
    private List<String> actions;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ModuleCount {
        private String targetType;
        private long count;
    }

}
