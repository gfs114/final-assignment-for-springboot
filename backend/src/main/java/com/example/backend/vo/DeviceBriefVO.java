package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DeviceBriefVO {

    private Long id;
    private String slug;
    private String category;
    private String brand;
    private String parentBrand;
    private String rootBrand;
    private String name;
    private String released;
    private String price;
    private BigDecimal priceValue;
    private String summary;
    private String image;
    private Map<String, String> specs;
    private Boolean favorited;
    /** 仅热门接口标识榜单来源，按发布时间补齐的设备为 false。 */
    private Boolean realHeat;

    public DeviceBriefVO(Long id, String slug, String category, String brand, String parentBrand, String rootBrand,
                         String name, String released, String price, BigDecimal priceValue, String summary, String image) {
        this(id, slug, category, brand, parentBrand, rootBrand, name, released, price, priceValue, summary, image, null, null, null);
    }

}
