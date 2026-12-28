package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * AI 联网搜索参考来源条目，供前端在回答底部展示可点击核验的外链卡片。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiWebSourceVO {

    private String title;

    private String url;

    private String domain;

    private String snippet;

}
