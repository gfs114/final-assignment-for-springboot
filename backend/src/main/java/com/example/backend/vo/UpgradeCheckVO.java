package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 跨代换机体检量化结果，包含时间跨度、核心指标跃升幅度、芯片跨代联动、痛点诊断及综合分级建议。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpgradeCheckVO {

    private String category;
    private DeviceBriefVO fromDevice;
    private DeviceBriefVO toDevice;
    private Integer releaseGapMonths;
    private String releaseGapLabel;
    private BigDecimal fromPriceValue;
    private BigDecimal toPriceValue;
    private BigDecimal priceDiff;
    private String priceSummary;
    private int upgradeScore;
    /** RECOMMEND_NOW / WAIT_DISCOUNT / HOLD_CURRENT */
    private String verdictLevel;
    private String verdictLabel;
    private String verdictSummary;
    private List<String> highlights = new ArrayList<>();
    private List<String> tradeoffs = new ArrayList<>();
    private List<UpgradeMetricDeltaVO> metrics = new ArrayList<>();
    private UpgradeChipComparisonVO chipComparison;
    private List<PainPointFindingVO> painPointFindings = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpgradeMetricDeltaVO {
        private String key;
        private String label;
        private String fromDisplay;
        private String toDisplay;
        private String deltaText;
        private Integer percentChange;
        /** up / down / same / info */
        private String direction;
        /** positive / negative / neutral */
        private String impact;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpgradeChipComparisonVO {
        private boolean available;
        private String chipCategory;
        private Long fromChipId;
        private String fromChipSlug;
        private String fromChipName;
        private String fromChipProcess;
        private String fromChipFreq;
        private String fromChipCore;
        private Long toChipId;
        private String toChipSlug;
        private String toChipName;
        private String toChipProcess;
        private String toChipFreq;
        private String toChipCore;
        private String summary;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PainPointFindingVO {
        private String key;
        private String label;
        /** improved / moderate / flat / regressed */
        private String status;
        private String statusLabel;
        private String detail;
    }

}
