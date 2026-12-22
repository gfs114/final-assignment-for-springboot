package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class PageQueryDTO {

    @NotNull(message = "请填写页码")
    @Min(value = 1, message = "页码不能小于 1")
    private Integer pageNum = 1;

    @NotNull(message = "请填写每页数量")
    @Min(value = 1, message = "每页数量不能小于 1")
    @Max(value = 100, message = "每页数量不能超过 100")
    private Integer pageSize = 20;
}
