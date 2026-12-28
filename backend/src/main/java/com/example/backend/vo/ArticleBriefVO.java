package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ArticleBriefVO {

    private Long id;
    private String title;
    private String category;
    private String summary;
    private String coverImage;
    private Long relatedDeviceId;
    private String relatedDeviceName;
    private Long authorId;
    private String authorNickname;
    private String authorRole;
    private Integer viewCount;
    private Integer status;
    private Boolean creatorManaged;
    private String reviewReason;
    private LocalDateTime submittedAt;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public ArticleBriefVO(Long id, String title, String category, String summary, String coverImage,
                          Long relatedDeviceId, Long authorId, Integer viewCount, Integer status,
                          LocalDateTime createdAt) {
        this.id = id;
        this.title = title;
        this.category = category;
        this.summary = summary;
        this.coverImage = coverImage;
        this.relatedDeviceId = relatedDeviceId;
        this.authorId = authorId;
        this.viewCount = viewCount;
        this.status = status;
        this.createdAt = createdAt;
    }

}
