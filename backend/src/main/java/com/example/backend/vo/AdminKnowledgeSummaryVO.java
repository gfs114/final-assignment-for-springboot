package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/** 后台知识库概览统计视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminKnowledgeSummaryVO {

    private long totalDocs;
    private long enabledDocs;
    private long disabledDocs;
    private long publishedArticleCount;
    private int indexedChunkCount;
    private String ragMode;
    private String activeProvider;
    private boolean indexInitialized;
    private LocalDateTime indexUpdatedAt;
    private List<CategoryCount> categoryCounts;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CategoryCount {
        private String category;
        private long count;
    }

}
