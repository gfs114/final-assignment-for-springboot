package com.example.backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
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
    @Max(value = 3, message = "品牌层级不能大于 3")
    private Integer level = 1;

    @Pattern(regexp = "^(independent|subbrand|subsidiary|historical_subbrand|returned_subbrand)$",
            message = "不支持的品牌关系类型")
    private String relationType = "independent";

    @Size(max = 255, message = "归属说明长度不能超过 255")
    private String relationNote = "";

    @Pattern(regexp = "^(?:[0-9]{4}-(?:0[1-9]|1[0-2]))?$", message = "生效开始时间格式应为 YYYY-MM")
    private String effectiveFrom;

    @Pattern(regexp = "^(?:[0-9]{4}-(?:0[1-9]|1[0-2]))?$", message = "生效结束时间格式应为 YYYY-MM")
    private String effectiveTo;

    @AssertTrue(message = "生效结束时间不能早于开始时间")
    public boolean isEffectiveWindowValid() {
        return effectiveFrom == null || effectiveFrom.isEmpty() || effectiveTo == null || effectiveTo.isEmpty()
                || effectiveFrom.compareTo(effectiveTo) <= 0;
    }

    @Size(max = 255, message = "Logo 路径长度不能超过 255")
    private String logo;

    private Integer sortOrder = 0;

}
