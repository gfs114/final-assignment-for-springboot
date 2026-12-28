package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 芯片与整机关系图谱聚合视图，按品牌泳道组织芯片谱系并附带关联整机、价格带及同代竞品推荐。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChipGraphVO implements Serializable {

    private String category;
    private String categoryLabel;
    private int totalChips;
    private int totalLinkedDevices;
    private List<String> availableBrands = new ArrayList<>();
    private List<String> availableYears = new ArrayList<>();
    private List<String> availableProcessNodes = new ArrayList<>();
    private List<ChipBrandLaneVO> lanes = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChipBrandLaneVO implements Serializable {
        private String brand;
        private int chipCount;
        private int linkedDeviceCount;
        private List<ChipNodeVO> chips = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChipNodeVO implements Serializable {
        private Long id;
        private String slug;
        private String category;
        private String brand;
        private String name;
        private String released;
        private String year;
        private String price;
        private BigDecimal priceValue;
        private String image;
        private String processNode;
        private Double processNm;
        private String maxFreqText;
        private String coreSummary;
        private String architecture;
        private Map<String, String> specs;
        private int linkedDeviceCount;
        private String priceRangeText;
        private BigDecimal minLinkedPrice;
        private BigDecimal maxLinkedPrice;
        private List<ChipLinkedDeviceVO> linkedDevices = new ArrayList<>();
        private List<ChipPeerVO> peerChips = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChipLinkedDeviceVO implements Serializable {
        private Long id;
        private String slug;
        private String name;
        private String brand;
        private String category;
        private String released;
        private String price;
        private BigDecimal priceValue;
        private String image;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChipPeerVO implements Serializable {
        private Long id;
        private String slug;
        private String brand;
        private String name;
        private String released;
        private String processNode;
        private String maxFreqText;
    }

}
