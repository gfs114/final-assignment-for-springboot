package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class ArticleDetailVO extends ArticleBriefVO {

    private Long submissionVersion;

    private String content;
    private DeviceBriefVO relatedDevice;
    private ArticleAdjacentVO prev;
    private ArticleAdjacentVO next;

}
