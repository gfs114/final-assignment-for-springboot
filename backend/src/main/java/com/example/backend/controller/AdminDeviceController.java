package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.dto.BatchIdsDTO;
import com.example.backend.dto.DeviceSaveDTO;
import com.example.backend.service.DeviceService;
import com.example.backend.vo.DeviceDetailVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端设备维护接口，统一受 ADMIN 角色保护，含无副作用后台详情读取与批量级联删除。
 */
@RestController
@RequestMapping("/api/admin/devices")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminDeviceController {

    private final DeviceService deviceService;

    @GetMapping("/{id}")
    public JsonResult<DeviceDetailVO> getDevice(@PathVariable Long id) {
        return JsonResult.success("查询成功", deviceService.getAdminDetailById(id));
    }

    @PostMapping
    public JsonResult<DeviceDetailVO> createDevice(@Valid @RequestBody DeviceSaveDTO dto) {
        return JsonResult.success("创建成功", deviceService.createDevice(dto));
    }

    @PutMapping("/{id}")
    public JsonResult<DeviceDetailVO> updateDevice(@PathVariable Long id, @Valid @RequestBody DeviceSaveDTO dto) {
        return JsonResult.success("更新成功", deviceService.updateDevice(id, dto));
    }

    @DeleteMapping("/{id}")
    public JsonResult<Void> deleteDevice(@PathVariable Long id) {
        deviceService.deleteDevice(id);
        return JsonResult.success("删除成功");
    }

    @DeleteMapping("/batch")
    public JsonResult<Map<String, Integer>> batchDeleteDevices(@Valid @RequestBody BatchIdsDTO dto) {
        int deletedCount = deviceService.batchDeleteDevices(dto.getIds());
        return JsonResult.success("批量删除成功", Map.of("deletedCount", deletedCount));
    }

}
