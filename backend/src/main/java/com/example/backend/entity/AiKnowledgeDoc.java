package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Set;

/** AI RAG 自定义知识库文档实体，对应 ai_knowledge_docs 表。 */
@Data
@TableName("ai_knowledge_docs")
public class AiKnowledgeDoc {

    public static final String CATEGORY_BUYING_GUIDE = "BUYING_GUIDE";
    public static final String CATEGORY_HARDWARE_GLOSSARY = "HARDWARE_GLOSSARY";
    public static final String CATEGORY_FAQ = "FAQ";
    public static final String CATEGORY_BRAND_POLICY = "BRAND_POLICY";
    public static final String CATEGORY_CUSTOM = "CUSTOM";

    public static final Set<String> VALID_CATEGORIES = Set.of(
            CATEGORY_BUYING_GUIDE,
            CATEGORY_HARDWARE_GLOSSARY,
            CATEGORY_FAQ,
            CATEGORY_BRAND_POLICY,
            CATEGORY_CUSTOM
    );

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    private String category;

    private String tags;

    private String sourceFilename;

    private String content;

    /** 是否参与 RAG 索引：1启用 / 0停用。 */
    private Integer enabled;

    private Long createdBy;

    private Long updatedBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;

    public static String categoryLabel(String category) {
        if (category == null) {
            return "自定义资料";
        }
        return switch (category) {
            case CATEGORY_BUYING_GUIDE -> "选购指南";
            case CATEGORY_HARDWARE_GLOSSARY -> "硬件术语";
            case CATEGORY_FAQ -> "常见问题";
            case CATEGORY_BRAND_POLICY -> "品牌与售后";
            default -> "自定义资料";
        };
    }

}
