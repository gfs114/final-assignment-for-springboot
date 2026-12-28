package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 参数对比规则预评结果：在调用大模型前即刻返回多维度量化胜负摘要，并兼作无 AI 时的离线兜底结论。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CompareRuleVerdictVO {

    private String category;
    private String scenario;
    private String scenarioLabel;
    private Long recommendedDeviceId;
    private String recommendedDeviceName;
    private String recommendedDeviceSlug;
    private String headline;
    private List<DimensionWinnerVO> dimensions = new ArrayList<>();
    private List<DeviceScoreVO> deviceScores = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DimensionWinnerVO {
        private String key;
        private String label;
        private List<Long> winnerIds = new ArrayList<>();
        private List<String> winnerNames = new ArrayList<>();
        private String note;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DeviceScoreVO {
        private Long deviceId;
        private String deviceName;
        private String deviceSlug;
        private int score;
        private List<String> strengths = new ArrayList<>();
        private List<String> watchouts = new ArrayList<>();
    }

}
