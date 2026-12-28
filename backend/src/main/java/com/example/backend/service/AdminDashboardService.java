package com.example.backend.service;

import com.example.backend.vo.CacheStatsVO;
import com.example.backend.vo.DashboardVO;
import com.example.backend.vo.HotRankingVO;
import com.example.backend.vo.PriceDistributionVO;

/** 管理概览统计、真实热度榜、价格区间分布与缓存运维服务接口。 */
public interface AdminDashboardService {

    DashboardVO getDashboard();

    /** 查询真实 Redis 热度榜 Top N，不混入按发布日期补齐的设备。 */
    HotRankingVO getHotRanking(String category, int limit);

    /** 查询指定品类的有效设备价格区间分布，暂无报价单独计数。 */
    PriceDistributionVO getPriceDistribution(String category);

    CacheStatsVO getCacheStats();

    /** 返回实际删除的缓存键数，热度榜不参与清理。 */
    long flushBusinessCache();

}
