package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单个价格区间统计项，采用 [minPrice, maxPrice) 半开区间避免边界重叠。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PriceBucketVO {

    private String label;
    private Long minPrice;
    private Long maxPrice;
    private Long count;

}
