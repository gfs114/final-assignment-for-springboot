package com.example.backend.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class BatchIdsDTO {

    @NotEmpty(message = "ID 列表不能为空")
    @Size(max = 100, message = "单次最多操作 100 条记录")
    private List<@NotNull(message = "ID 不能为空") @Positive(message = "ID 必须为正整数") Long> ids;

}
