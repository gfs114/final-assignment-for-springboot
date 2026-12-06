package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("brands")
public class Brand {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private String parentName;

    private String rootName;

    private Integer level;

    private String relationType;

    private String relationNote;

    private String effectiveFrom;

    private String effectiveTo;

    private String logo;

    private Integer sortOrder;

    @TableLogic
    private Integer deleted;

}
