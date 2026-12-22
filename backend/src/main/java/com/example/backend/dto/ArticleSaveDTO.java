package com.example.backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.nio.charset.StandardCharsets;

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

    // MySQL TEXT 按字节限制容量，中文和表情不能按字符数估算。
    @AssertTrue(message = "正文超过 65535 字节，请缩短内容后再保存")
    public boolean isContentSizeValid() {
        return content == null || content.getBytes(StandardCharsets.UTF_8).length <= 65535;
    }

    @Positive(message = "关联设备 ID 必须为正整数")
    private Long relatedDeviceId;

    @NotNull(message = "文章状态不能为空")
    @Min(value = 0, message = "文章状态仅允许 0 或 1")
    @Max(value = 1, message = "文章状态仅允许 0 或 1")
    private Integer status = 1;

}
