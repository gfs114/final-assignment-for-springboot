package com.example.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CorrectionSubmitDTO {
    @NotNull(message = "请选择设备")
    @Positive(message = "设备编号无效")
    private Long deviceId;

    @NotBlank(message = "请选择纠错字段")
    @Size(max = 80, message = "纠错字段过长")
    private String fieldKey;

    @NotNull(message = "缺少原始值，请刷新")
    @Size(max = 16383, message = "原始参数过长")
    private String oldValue;

    @NotBlank(message = "请填写建议值")
    @Size(max = 512, message = "建议值不能超过 512 字")
    private String newValue;

    @NotBlank(message = "请填写纠错依据")
    @Size(max = 512, message = "纠错依据不能超过 512 字")
    private String evidence;
}
