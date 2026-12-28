package com.example.backend.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 设备分页检索与多维筛选参数。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DevicePageQueryDTO extends PageQueryDTO {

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

    @NotNull(message = "请指定排序方向")
    private Boolean isAsc = false;

}
