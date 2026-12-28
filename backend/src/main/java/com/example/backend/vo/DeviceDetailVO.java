package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DeviceDetailVO extends DeviceBriefVO {

    private Long editVersion;

    private Map<String, String> specs = new LinkedHashMap<>();
    /** 分组完整技术规格（未收录外部详细参数的机型为 null）。 */
    private DeviceDetailSpecsVO detailSpecs;
    private List<DeviceSkuVO> skus = new ArrayList<>();
    private String source;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private BrandTreeVO brandInfo;
    private List<DeviceBriefVO> relatedChips = new ArrayList<>();
    private List<DeviceBriefVO> relatedDevices = new ArrayList<>();
    private List<ArticleBriefVO> relatedArticles = new ArrayList<>();
    private List<DeviceBriefVO> similarDevices = new ArrayList<>();

}
