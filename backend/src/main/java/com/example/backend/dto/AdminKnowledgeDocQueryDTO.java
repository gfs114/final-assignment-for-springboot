package com.example.backend.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 后台知识库文档分页检索参数。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AdminKnowledgeDocQueryDTO extends PageQueryDTO {

    @Size(max = 40, message = "知识分类长度不能超过 40 个字符")
    private String category;

    /** 索引状态筛选：true 仅启用 / false 仅停用 / null 全部。 */
    private Boolean enabled;

    @Size(max = 100, message = "关键词长度不能超过 100 个字符")
    private String keyword;

}
