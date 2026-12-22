package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 按品类聚合的设备价格分布统计，将无数值报价的设备单独计数。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PriceDistributionVO {

    private String category;
    private String categoryLabel;
    private Long totalCount;
    private Long pricedCount;
    private Long unpricedCount;
    private List<PriceBucketVO> buckets;

}
