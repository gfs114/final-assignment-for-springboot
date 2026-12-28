package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 后台 RAG 召回测试结果视图。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminKnowledgeSearchVO {

    private String ragMode;
    private String activeProvider;
    private long durationMs;
    private int indexedChunkCount;
    private List<Hit> hits;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Hit {
        private String title;
        private String sourceType;
        private String category;
        private String url;
        private String content;
        private double score;
        private String matchType;
    }

}
