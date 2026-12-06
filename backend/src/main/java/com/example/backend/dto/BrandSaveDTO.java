package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class BrandSaveDTO {

    @NotBlank(message = "品牌名称不能为空")
    @Size(max = 64, message = "品牌名称长度不能超过 64")
    private String name;

    @Size(max = 64, message = "父品牌名称长度不能超过 64")
    private String parentName;

    @Size(max = 64, message = "根品牌名称长度不能超过 64")
    private String rootName;

    @Min(value = 1, message = "品牌层级不能小于 1")
    @Max(value = 5, message = "品牌层级不能大于 5")
    private Integer level = 1;

    @Size(max = 32, message = "关系类型长度不能超过 32")
    private String relationType = "independent";

    @Size(max = 255, message = "归属说明长度不能超过 255")
    private String relationNote = "";

    @Size(max = 16, message = "生效起始时间长度不能超过 16")
    private String effectiveFrom;

    @Size(max = 16, message = "生效截止时间长度不能超过 16")
    private String effectiveTo;

    @Size(max = 255, message = "Logo 路径长度不能超过 255")
    private String logo;

    private Integer sortOrder = 0;

}
