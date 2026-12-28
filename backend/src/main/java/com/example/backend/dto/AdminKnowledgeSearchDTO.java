package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 后台 RAG 召回测试请求参数。 */
@Data
public class AdminKnowledgeSearchDTO {

    @NotBlank(message = "请输入要测试的检索问题")
    @Size(max = 300, message = "测试问题长度不能超过 300 个字符")
    private String query;

    @Min(value = 1, message = "返回条数不能小于 1")
    @Max(value = 8, message = "返回条数不能超过 8")
    private Integer topK = 5;

}
