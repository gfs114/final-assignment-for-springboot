package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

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

}
