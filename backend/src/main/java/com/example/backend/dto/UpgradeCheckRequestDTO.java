package com.example.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 跨代换机体检与 AI 换机评估请求参数。
 */
@Data
public class UpgradeCheckRequestDTO {

    @NotNull(message = "请选择当前在用旧机")
    @Positive(message = "旧机 ID 无效")
    private Long fromDeviceId;

    @NotNull(message = "请选择意向新机")
    @Positive(message = "新机 ID 无效")
    private Long toDeviceId;

    @Size(max = 5, message = "最多选择 5 项当前痛点")
    private List<@Size(max = 32, message = "痛点标识过长") String> painPoints = new ArrayList<>();

    @Size(max = 120, message = "补充说明请控制在 120 字以内")
    private String customNeed;

}
