package com.example.backend.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** 管理端操作审计日志分页检索参数。 */
@Getter
@Setter
public class AdminLogPageQueryDTO extends PageQueryDTO {

    @Size(max = 32, message = "模块标识不能超过 32 个字符")
    private String targetType;

    @Size(max = 32, message = "操作动作不能超过 32 个字符")
    private String action;

    @Size(max = 64, message = "关键词不能超过 64 个字符")
    private String keyword;

    @Pattern(regexp = "^(|\\d{4}-\\d{2}-\\d{2})$", message = "开始日期格式须为 yyyy-MM-dd")
    private String startDate;

    @Pattern(regexp = "^(|\\d{4}-\\d{2}-\\d{2})$", message = "结束日期格式须为 yyyy-MM-dd")
    private String endDate;

}
