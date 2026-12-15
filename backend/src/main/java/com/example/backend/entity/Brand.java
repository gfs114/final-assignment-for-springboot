package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 品牌实体，对应 brands 表，维护多级父子品牌层级与历史归属时间窗。
 * 对后台允许主动清空的父品牌、Logo 与起止年月字段显式启用 ALWAYS 更新策略。
 */
@Data
@TableName("brands")
public class Brand {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String parentName;

    private String rootName;

    private Integer level;

    private String relationType;

    private String relationNote;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String effectiveFrom;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String effectiveTo;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String logo;

    private Integer sortOrder;

    @TableLogic
    private Integer deleted;

}
