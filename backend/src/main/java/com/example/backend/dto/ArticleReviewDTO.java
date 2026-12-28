package com.example.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理员审核创作者投稿请求参数；退回时必须填写修改意见。
 */
@Data
public class ArticleReviewDTO {

    @NotNull(message = "请重新打开稿件获取送审版本")
    @PositiveOrZero(message = "送审版本无效")
    private Long submissionVersion;

    @NotNull(message = "请选择审核结果")
    private Boolean approved;

    @Size(max = 500, message = "审核意见长度不能超过 500")
    private String reason;

}
