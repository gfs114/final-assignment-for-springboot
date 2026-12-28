package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.DeviceDetailSpecs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Set;

/** 详情页按设备查询来源快照和已由站内审核接管的规格字段。 */
@Mapper
public interface DeviceDetailSpecsMapper extends BaseMapper<DeviceDetailSpecs> {

    @Select("""
            SELECT DISTINCT SUBSTRING(field_key, 7)
            FROM device_corrections
            WHERE device_id = #{deviceId} AND status = 'APPROVED' AND field_key LIKE 'specs.%'
            """)
    Set<String> selectReviewedKeys(@Param("deviceId") Long deviceId);
}
