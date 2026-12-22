package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UserPageQueryDTO extends PageQueryDTO {

    private String keyword;

    @Pattern(regexp = "^(USER|REVIEWER|ADMIN)$", message = "角色仅允许 USER、REVIEWER 或 ADMIN")
    private String role;

    @Min(value = 0, message = "状态仅允许 0 或 1")
    @Max(value = 1, message = "状态仅允许 0 或 1")
    private Integer status;
}
