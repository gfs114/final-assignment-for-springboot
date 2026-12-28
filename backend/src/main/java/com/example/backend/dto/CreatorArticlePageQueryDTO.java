package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 创作者查询本人稿件列表的筛选参数。
 */
@Getter
@Setter
public class CreatorArticlePageQueryDTO extends PageQueryDTO {

    @Pattern(regexp = "^(review|news|guide)$", message = "文章分类仅允许 review、news、guide")
    private String category;

    @Min(value = 0, message = "状态仅允许 0、1、2 或 3")
    @Max(value = 3, message = "状态仅允许 0、1、2 或 3")
    private Integer status;

    @Size(max = 50, message = "搜索关键词不能超过 50 个字符")
    private String keyword;

}
