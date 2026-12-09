package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DeviceSkuVO {

    private Long id;
    private String ram;
    private String rom;
    private String edition;
    private String label;
    private String price;
    private BigDecimal priceValue;
    private Long zolId;
    private Integer sortOrder;

}
