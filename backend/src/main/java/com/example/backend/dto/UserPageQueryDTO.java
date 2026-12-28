package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** 后台用户分页检索参数。 */
@Getter
@Setter
public class UserPageQueryDTO extends PageQueryDTO {

    @Size(max = 50, message = "搜索关键词不能超过 50 个字符")
    private String keyword;

    @Pattern(regexp = "^(USER|REVIEWER|ADMIN)$", message = "角色仅允许 USER、REVIEWER 或 ADMIN")
    private String role;

    @Min(value = 0, message = "状态仅允许 0 或 1")
    @Max(value = 1, message = "状态仅允许 0 或 1")
    private Integer status;
}
