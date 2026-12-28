package com.example.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 后台新建或更新知识库文档请求参数。 */
@Data
public class AdminKnowledgeDocSaveDTO {

    @NotBlank(message = "请填写文档标题")
    @Size(max = 150, message = "文档标题不能超过 150 个字符")
    private String title;

    @NotBlank(message = "请选择知识分类")
    @Size(max = 40, message = "知识分类长度不能超过 40 个字符")
    private String category;

    @Size(max = 255, message = "标签总长度不能超过 255 个字符")
    private String tags;

    @NotBlank(message = "请填写知识正文内容")
    @Size(max = 60000, message = "单篇知识正文不能超过 60000 字")
    private String content;

    private Boolean enabled = Boolean.TRUE;

}
