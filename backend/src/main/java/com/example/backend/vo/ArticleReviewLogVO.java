package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 管理员测评投稿审核日志条目。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ArticleReviewLogVO {

    private Long logId;
    private Long articleId;
    private String articleTitle;
    private Long authorId;
    private String authorNickname;
    private Long operatorId;
    private String operatorNickname;
    private String action;
    private String reason;
    private LocalDateTime createdAt;

}
