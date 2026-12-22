package com.example.backend.dto;

import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CorrectionPageQueryDTO extends PageQueryDTO {
    @Pattern(regexp = "PENDING|WITHDRAWN|APPROVED|REJECTED", message = "工单状态无效")
    private String status;
}
