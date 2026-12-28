package com.example.backend.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** 前台文章分页检索参数。 */
@Getter
@Setter
public class ArticlePageQueryDTO extends PageQueryDTO {

    @Pattern(regexp = "^(review|news|guide)$", message = "文章分类仅允许 review、news、guide")
    private String category;

    @Size(max = 50, message = "搜索关键词不能超过 50 个字符")
    private String keyword;

    @Pattern(regexp = "^(createdAt|viewCount)$", message = "文章排序仅支持创建时间或浏览量")
    private String orderBy;
}
