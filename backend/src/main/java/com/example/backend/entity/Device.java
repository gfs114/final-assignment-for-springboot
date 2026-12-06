package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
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

@Data
@TableName(value = "devices", autoResultMap = true)
public class Device {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String slug;

    private String category;

    private String brand;

    private String parentBrand;

    private String rootBrand;

    private String name;

    private String released;

    private String price;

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
