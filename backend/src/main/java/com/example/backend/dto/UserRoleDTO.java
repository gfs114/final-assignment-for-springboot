package com.example.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class UserRoleDTO {

    @NotBlank(message = "角色不能为空")
    @Pattern(regexp = "^(USER|REVIEWER|ADMIN)$", message = "角色仅允许 USER、REVIEWER 或 ADMIN")
    private String role;

}
