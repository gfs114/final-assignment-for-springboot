package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 设备详情扩展的完整技术规格，包含来源信息与分组参数。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DeviceDetailSpecsVO {

    private String sourceType;
    private String sourceLabel;
    private String sourceUrl;
    private List<DeviceSpecSectionVO> sections;

}
