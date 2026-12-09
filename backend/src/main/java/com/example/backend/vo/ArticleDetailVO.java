package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class ArticleDetailVO extends ArticleBriefVO {

    private String content;
    private LocalDateTime updatedAt;
    private DeviceBriefVO relatedDevice;
    private ArticleAdjacentVO prev;
    private ArticleAdjacentVO next;

}
