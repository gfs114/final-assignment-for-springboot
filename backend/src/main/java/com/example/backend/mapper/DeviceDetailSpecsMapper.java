package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.DeviceDetailSpecs;
import org.apache.ibatis.annotations.Mapper;

/** 设备分组详细规格访问入口，仅按 deviceId 单条读取或随设备维护。 */
@Mapper
public interface DeviceDetailSpecsMapper extends BaseMapper<DeviceDetailSpecs> {
}
