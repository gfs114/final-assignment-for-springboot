package com.example.backend.service;

import com.example.backend.vo.CacheStatsVO;
import com.example.backend.vo.DashboardVO;

public interface AdminDashboardService {

    DashboardVO getDashboard();

    CacheStatsVO getCacheStats();

    long flushBusinessCache();

}
