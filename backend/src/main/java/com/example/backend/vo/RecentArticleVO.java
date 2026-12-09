package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecentArticleVO {

    private Long id;
    private String title;
    private Integer status;
    private LocalDateTime updatedAt;

}
