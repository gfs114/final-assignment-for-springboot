package com.example.backend.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Objects;

@Data
@TableName("articles")
public class Article {

    /** 文章状态常量：0草稿 / 1已发布 / 2待审核 / 3已退回。 */
    public static final int STATUS_DRAFT = 0;
    public static final int STATUS_PUBLISHED = 1;
    public static final int STATUS_PENDING = 2;
    public static final int STATUS_REJECTED = 3;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long submissionVersion;

    private String title;

    private String category;

    private String summary;

    private String coverImage;

    private String content;

    private Long relatedDeviceId;

    private Long authorId;

    private Integer viewCount;

    private Integer status;

    /** 稿件进入创作中心后始终走审校流程，撤回和作者角色变化不改变来源。 */
    private Boolean creatorManaged;

    private String reviewReason;

    private LocalDateTime submittedAt;

    private Long reviewedBy;

    private LocalDateTime reviewedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;

    /** 同时检查旧审核记录，防止迁移前的投稿因来源标记缺失而被直接上架。 */
    public boolean requiresReview() {
        return Boolean.TRUE.equals(creatorManaged) || submittedAt != null || reviewedBy != null
                || reviewedAt != null || reviewReason != null
                || Objects.equals(status, STATUS_PENDING) || Objects.equals(status, STATUS_REJECTED);
    }
}
