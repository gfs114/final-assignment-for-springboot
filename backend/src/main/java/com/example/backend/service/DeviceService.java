package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.DevicePageQueryDTO;
import com.example.backend.dto.DeviceSaveDTO;
import com.example.backend.entity.Device;
import com.example.backend.vo.CategoryStatVO;
import com.example.backend.vo.CompareVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailVO;

import java.util.List;

public interface DeviceService extends IService<Device> {

    List<CategoryStatVO> getCategoryStats();

    List<CategoryStatVO> queryCategoryStats();

    PageVO<DeviceBriefVO> pageDevices(DevicePageQueryDTO query);

    List<DeviceBriefVO> getHotDevices(String category, int limit);

    DeviceDetailVO getDetailBySlug(String slug);

    DeviceDetailVO getDetailById(Long id);

    DeviceDetailVO getAdminDetailById(Long id);

    CompareVO compareDevices(String idsParam);

    DeviceDetailVO createDevice(DeviceSaveDTO dto);

    DeviceDetailVO updateDevice(Long id, DeviceSaveDTO dto);

    void deleteDevice(Long id);

    int batchDeleteDevices(List<Long> ids);

    DeviceBriefVO toBriefVO(Device device);

    void evictDeviceDetailCacheById(Long id);

}
