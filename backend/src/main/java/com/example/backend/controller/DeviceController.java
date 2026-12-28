package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.DevicePageQueryDTO;
import com.example.backend.service.DeviceService;
import com.example.backend.vo.CategoryStatVO;
import com.example.backend.vo.CompareVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 前台设备公开查询接口，提供品类统计、分页筛选、热门榜单、多机参数对比及设备详情查询。
 */
@RestController
@RequestMapping("/api/devices")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceService deviceService;

    @GetMapping("/stats/categories")
    public JsonResult<List<CategoryStatVO>> getCategoryStats() {
        return JsonResult.success("查询成功", deviceService.getCategoryStats());
    }

    @PostMapping("/page")
    public JsonResult<PageVO<DeviceBriefVO>> pageDevices(@Valid @RequestBody DevicePageQueryDTO query) {
        return JsonResult.success("查询成功", deviceService.pageDevices(query));
    }

    @GetMapping("/hot")
    public JsonResult<List<DeviceBriefVO>> getHotDevices(
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "8") int limit) {
        return JsonResult.success("查询成功", deviceService.getHotDevices(category, limit));
    }

    @GetMapping("/compare")
    public JsonResult<CompareVO> compareDevices(
            @RequestParam String ids,
            @RequestParam(defaultValue = "false") boolean includeDetail) {
        return JsonResult.success("查询成功", deviceService.compareDevices(ids, includeDetail));
    }

    @GetMapping("/id/{id}")
    public JsonResult<DeviceDetailVO> getDetailById(@PathVariable Long id) {
        return JsonResult.success("查询成功", deviceService.getDetailById(id));
    }

    @GetMapping("/{slug}")
    public JsonResult<DeviceDetailVO> getDetailBySlug(@PathVariable String slug) {
        return JsonResult.success("查询成功", deviceService.getDetailBySlug(slug));
    }

}
