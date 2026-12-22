package com.example.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CorrectionReviewDTO {
    @NotNull(message = "请选择审核结果")
    private Boolean approved;

    @Size(max = 512, message = "审核意见不能超过 512 字")
    private String reason;
}
