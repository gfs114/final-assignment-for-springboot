package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.service.AdminDashboardService;
import com.example.backend.vo.DashboardVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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

}
