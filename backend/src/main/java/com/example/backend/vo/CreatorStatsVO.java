package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 创作中心顶部统计数据，展示当前创作者各状态稿件数与累计阅读量。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreatorStatsVO {

    private long totalCount;
    private long draftCount;
    private long pendingCount;
    private long rejectedCount;
    private long publishedCount;
    private long totalViews;
    private String authorRole;
    private String authorNickname;

}
