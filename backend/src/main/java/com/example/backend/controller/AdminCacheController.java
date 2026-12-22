package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.service.AdminDashboardService;
import com.example.backend.vo.CacheStatsVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 缓存统计包含热度榜，清理操作仅删除可从数据库重建的缓存，保留累计热度。 */
@RestController
@RequestMapping("/api/admin/cache")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminCacheController {

    private final AdminDashboardService adminDashboardService;

    @GetMapping("/stats")
    public JsonResult<CacheStatsVO> getCacheStats() {
        return JsonResult.success("查询成功", adminDashboardService.getCacheStats());
    }

    @DeleteMapping("/flush")
    public JsonResult<Map<String, Long>> flushCache() {
        long deleted = adminDashboardService.flushBusinessCache();
        return JsonResult.success("业务缓存已清理", Map.of("deletedKeys", deleted));
    }

}
