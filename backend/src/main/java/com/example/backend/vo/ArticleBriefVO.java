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
    private Long authorId;
    private Integer viewCount;
    private Integer status;
    private LocalDateTime createdAt;

}
