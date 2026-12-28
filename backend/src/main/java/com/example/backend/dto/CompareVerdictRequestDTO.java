package com.example.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 参数对比 AI 场景裁决请求参数，限制 2~4 台同品类设备与可选的自定义场景诉求。
 */
@Data
public class CompareVerdictRequestDTO {

    @NotEmpty(message = "请选择 2 至 4 台设备进行裁决")
    @Size(min = 2, max = 4, message = "请选择 2 至 4 台设备进行裁决")
    private List<@NotNull(message = "设备 ID 不能为空") @Positive(message = "设备 ID 必须为正整数") Long> deviceIds;

    @NotBlank(message = "请选择使用场景")
    @Size(max = 32, message = "场景标识长度不能超过 32")
    private String scenario;

    @Size(max = 120, message = "补充需求请控制在 120 字以内")
    private String customNeed;

}
