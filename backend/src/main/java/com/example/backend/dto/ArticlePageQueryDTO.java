package com.example.backend.dto;

import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ArticlePageQueryDTO extends PageQueryDTO {

    @Pattern(regexp = "^(review|news|guide)$", message = "文章分类仅允许 review、news、guide")
    private String category;

    private String keyword;

    @Pattern(regexp = "^(createdAt|viewCount)$", message = "文章排序仅支持创建时间或浏览量")
    private String orderBy;
}
