package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("device_skus")
public class DeviceSku {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long deviceId;

    private String ram;

    private String rom;

    private String edition;

    private String label;

    private String price;

    private BigDecimal priceValue;

    private Long zolId;

    private Integer sortOrder;

}
