package com.example.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ArticleSaveDTO {

    @NotBlank(message = "文章标题不能为空")
    @Size(max = 200, message = "文章标题长度不能超过 200")
    private String title;

    @NotBlank(message = "文章分类不能为空")
    @Pattern(regexp = "^(review|news|guide)$", message = "文章分类仅允许 review、news、guide")
    private String category;

    @Size(max = 500, message = "摘要长度不能超过 500")
    private String summary;

    @Size(max = 255, message = "封面图路径长度不能超过 255")
    private String coverImage;

    @NotBlank(message = "文章正文不能为空")
    private String content;

    private Long relatedDeviceId;

    @Min(value = 0, message = "文章状态仅允许 0 或 1")
    @Max(value = 1, message = "文章状态仅允许 0 或 1")
    private Integer status = 1;

}
