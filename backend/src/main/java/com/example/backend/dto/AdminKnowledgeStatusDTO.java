package com.example.backend.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 知识库文档启用/停用切换参数。 */
@Data
public class AdminKnowledgeStatusDTO {

    @NotNull(message = "请指定是否启用该知识文档")
    private Boolean enabled;

}
