package com.example.backend.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 后台知识库文档列表与详情视图对象。 */
@Data
public class AdminKnowledgeDocVO {

    private Long id;
    private String title;
    private String category;
    private String tags;
    private String sourceFilename;
    private String content;
    private Boolean enabled;
    private Integer charCount;
    private Integer chunkCount;
    private Long updatedBy;
    private String updatedByNickname;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
