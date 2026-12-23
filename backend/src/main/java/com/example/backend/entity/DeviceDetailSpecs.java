package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 设备分组详细规格扩展实体，与 devices 表按主键一对一关联。
 * sections 列保留原始 JSON 文本，由详情服务按需解析为强类型 VO，避免泛型擦除带来的反序列化歧义。
 */
@Data
@TableName("device_detail_specs")
public class DeviceDetailSpecs {

    /** 关联 devices.id，非自增主键。 */
    @TableId(value = "device_id", type = IdType.INPUT)
    private Long deviceId;

    /** 来源类型：official（厂商官方）或 reference（参数库参考）。 */
    private String sourceType;

    /** 面板展示用来源标签。 */
    private String sourceLabel;

    /** 厂商官网规格页链接，非官方来源留空。 */
    private String sourceUrl;

    /** 分组规格 JSON 原始文本：[{title, items:[{label, value}]}]。 */
    private String sections;

    private LocalDateTime updatedAt;

}
