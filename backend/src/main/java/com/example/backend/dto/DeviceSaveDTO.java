package com.example.backend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
public class DeviceSaveDTO {

    /** 新增时由服务器初始化，更新时必须提交打开编辑页时的版本。 */
    @PositiveOrZero(message = "设备版本无效")
    private Long editVersion;

    @NotBlank(message = "设备 slug 不能为空")
    @Size(max = 120, message = "设备 slug 长度不能超过 120")
    @Pattern(regexp = "^[a-z0-9-]+$", message = "设备 slug 仅允许小写字母、数字和连字符")
    private String slug;

    @NotBlank(message = "品类不能为空")
    private String category;

    @NotBlank(message = "品牌不能为空")
    @Size(max = 64, message = "品牌长度不能超过 64")
    private String brand;

    @Size(max = 64, message = "父品牌长度不能超过 64")
    private String parentBrand;

    @Size(max = 64, message = "根品牌长度不能超过 64")
    private String rootBrand;

    @NotBlank(message = "设备名称不能为空")
    @Size(max = 160, message = "设备名称长度不能超过 160")
    private String name;

    @Pattern(regexp = "^(?:[0-9]{4}-(?:0[1-9]|1[0-2]))?$", message = "发布年月格式应为 YYYY-MM")
    private String released;

    @Size(max = 64, message = "价格文案长度不能超过 64")
    private String price;

    @DecimalMin(value = "0", message = "价格数值不能小于 0")
    @Digits(integer = 8, fraction = 2, message = "价格最多 8 位整数、2 位小数")
    private BigDecimal priceValue;

    @Size(max = 512, message = "简介长度不能超过 512")
    private String summary;

    private Map<@NotBlank(message = "规格参数名不能为空") String, String> specs;

    @Size(max = 255, message = "图片路径长度不能超过 255")
    private String image;

    @Size(max = 32, message = "来源长度不能超过 32")
    private String source;

    private List<@Valid DeviceSkuSaveDTO> skus;

}
