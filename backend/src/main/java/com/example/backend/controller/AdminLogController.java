package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminLogPageQueryDTO;
import com.example.backend.service.AdminLogService;
import com.example.backend.vo.AdminLogSummaryVO;
import com.example.backend.vo.AdminLogVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 管理员全站操作审计日志接口：分页多维检索、模块概览统计与历史日志按天清理。 */
@Validated
@RestController
@RequestMapping("/api/admin/logs")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminLogController {

    private final AdminLogService adminLogService;

    @GetMapping
    public JsonResult<PageVO<AdminLogVO>> listLogs(@Valid @ModelAttribute AdminLogPageQueryDTO query) {
        return JsonResult.success("查询成功", adminLogService.pageLogs(query));
    }

    @GetMapping("/summary")
    public JsonResult<AdminLogSummaryVO> getSummary() {
        return JsonResult.success("查询成功", adminLogService.getSummary());
    }

    @DeleteMapping("/cleanup")
    public JsonResult<Map<String, Object>> cleanupLogs(
            @RequestParam(defaultValue = "90")
            @Min(value = 7, message = "日志保留天数不能少于 7 天")
            @Max(value = 3650, message = "日志保留天数不能超过 3650 天")
            int keepDays) {
        int deleted = adminLogService.cleanupExpiredLogs(keepDays);
        return JsonResult.success("历史日志清理完成", Map.of("keepDays", keepDays, "deletedCount", deleted));
    }

}
