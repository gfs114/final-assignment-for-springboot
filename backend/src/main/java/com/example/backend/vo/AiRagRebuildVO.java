package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** RAG 知识库重建结果视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiRagRebuildVO {

    private String ragMode;
    private int documentCount;
    private int articleCount;
    private long durationMs;
    private LocalDateTime updatedAt;
    /** 本次构建是否已实际发布生效；若被更新的并发构建或文章变更超越则为 false。 */
    private boolean published = true;
    /** 发布状态：PUBLISHED（已发布生效）/ SUPERSEDED（旧任务已跳过发布）。 */
    private String status = "PUBLISHED";
    /** 参与本次索引的自定义知识文档篇数。 */
    private int knowledgeDocCount;

    public AiRagRebuildVO(String ragMode, int documentCount, int articleCount, long durationMs, LocalDateTime updatedAt) {
        this(ragMode, documentCount, articleCount, durationMs, updatedAt, true, "PUBLISHED", 0);
    }

    public AiRagRebuildVO(String ragMode, int documentCount, int articleCount, long durationMs, LocalDateTime updatedAt,
                          boolean published, String status) {
        this(ragMode, documentCount, articleCount, durationMs, updatedAt, published, status, 0);
    }

}
