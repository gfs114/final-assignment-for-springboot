package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DashboardVO {

    private Long totalDevices;
    private Long totalBrands;
    private Long totalUsers;
    private Long totalArticles;
    private List<CategoryStatVO> categoryStats;
    private CacheStatsVO cacheStats;
    private List<RecentDeviceVO> recentDevices;
    private List<RecentArticleVO> recentArticles;
    private HotRankingVO hotRanking;
    private PriceDistributionVO priceDistribution;

}
