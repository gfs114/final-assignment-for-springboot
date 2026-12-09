package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class ArticleBatchStatusDTO {

    @NotEmpty(message = "文章 ID 列表不能为空")
    @Size(max = 100, message = "单次最多操作 100 条记录")
    private List<@NotNull(message = "ID 不能为空") @Positive(message = "ID 必须为正整数") Long> ids;

    @NotNull(message = "文章状态不能为空")
    @Min(value = 0, message = "文章状态仅允许 0 或 1")
    @Max(value = 1, message = "文章状态仅允许 0 或 1")
    private Integer status;

}
