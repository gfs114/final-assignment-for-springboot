package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.service.AdminDashboardService;
import com.example.backend.vo.DashboardVO;
import com.example.backend.vo.HotRankingVO;
import com.example.backend.vo.PriceDistributionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 管理概览同时提供业务统计、真实热度榜、分类价格分布与缓存状态，缓存不可用时仍返回数据库指标。 */
@RestController
@RequestMapping("/api/admin/dashboard")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminDashboardController {

    private final AdminDashboardService adminDashboardService;

    @GetMapping
    public JsonResult<DashboardVO> getDashboard() {
        return JsonResult.success("查询成功", adminDashboardService.getDashboard());
    }

    @GetMapping("/hot")
    public JsonResult<HotRankingVO> getHotRanking(
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "10") int limit) {
        return JsonResult.success("查询成功", adminDashboardService.getHotRanking(category, limit));
    }

    @GetMapping("/price-distribution")
    public JsonResult<PriceDistributionVO> getPriceDistribution(
            @RequestParam(defaultValue = "phones") String category) {
        return JsonResult.success("查询成功", adminDashboardService.getPriceDistribution(category));
    }

}
