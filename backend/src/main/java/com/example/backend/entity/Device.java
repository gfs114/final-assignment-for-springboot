package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.example.backend.config.ToolsJacksonMapTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 数码设备实体，对应 devices 表；specs 字段通过 Jackson 3 TypeHandler 映射 JSON 规格参数，
 * parentBrand 与 priceValue 启用 ALWAYS 更新策略以支持后台清空操作。
 */
@Data
@TableName(value = "devices", autoResultMap = true)
public class Device {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long editVersion;

    private String slug;

    private String category;

    private String brand;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String parentBrand;

    private String rootBrand;

    private String name;

    private String released;

    private String price;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal priceValue;

    private String summary;

    @TableField(typeHandler = ToolsJacksonMapTypeHandler.class)
    private Map<String, String> specs;

    private String image;

    private String source;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;

}
