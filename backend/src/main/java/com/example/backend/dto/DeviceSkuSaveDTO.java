package com.example.backend.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class DeviceSkuSaveDTO {

    @Size(max = 32, message = "运行内存长度不能超过 32")
    private String ram;

    @Size(max = 32, message = "机身存储长度不能超过 32")
    private String rom;

    @Size(max = 120, message = "版本配置长度不能超过 120")
    private String edition;

    @Size(max = 160, message = "配置标签长度不能超过 160")
    private String label;

    @Size(max = 64, message = "配置价格文案长度不能超过 64")
    private String price;

    @DecimalMin(value = "0", message = "配置价格数值不能小于 0")
    @Digits(integer = 8, fraction = 2, message = "价格最多 8 位整数、2 位小数")
    private BigDecimal priceValue;

    private Integer sortOrder;

}
