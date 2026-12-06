package com.example.backend.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class DevicePageQueryDTO {

    @Min(value = 1, message = "页码不能小于 1")
    private Integer pageNum = 1;

    @Min(value = 1, message = "每页数量不能小于 1")
    @Max(value = 100, message = "每页数量不能超过 100")
    private Integer pageSize = 20;

    private String category;

    @Size(max = 64, message = "品牌长度不能超过 64 个字符")
    private String brand;

    private Boolean includeSubBrands = true;

    @Size(max = 50, message = "搜索关键词不能超过 50 个字符")
    private String keyword;

    @Min(value = 2000, message = "起始年份不合法")
    @Max(value = 2100, message = "起始年份不合法")
    private Integer yearFrom;

    @Min(value = 2000, message = "结束年份不合法")
    @Max(value = 2100, message = "结束年份不合法")
    private Integer yearTo;

    @DecimalMin(value = "0", message = "最低价格不能小于 0")
    private BigDecimal minPrice;

    @DecimalMin(value = "0", message = "最高价格不能小于 0")
    private BigDecimal maxPrice;

    @Pattern(regexp = "^(released|priceValue|id)$", message = "不支持的排序字段")
    private String orderBy = "released";

    private Boolean isAsc = false;

}
