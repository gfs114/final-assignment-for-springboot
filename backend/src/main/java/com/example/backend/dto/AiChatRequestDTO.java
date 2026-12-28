package com.example.backend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 前台 AI 流式对话入参，附带当前浏览页面上下文以支持全站感知导购。
 */
@Data
public class AiChatRequestDTO {

    @NotBlank(message = "会话标识不能为空")
    @Pattern(regexp = "^[a-zA-Z0-9_-]{8,64}$", message = "会话标识格式无效")
    private String conversationId;

    @Pattern(regexp = "^[a-zA-Z0-9_-]{8,64}$", message = "访客标识格式无效")
    private String visitorId;

    @NotBlank(message = "请输入您想咨询的内容")
    @Size(max = 1000, message = "单次提问不能超过 1000 字")
    private String message;

    /** 是否开启本轮联网搜索（默认 false，仅用户勾选联网开关时启用） */
    private Boolean webSearch;

    @Valid
    private PageContext pageContext;

    @Data
    public static class PageContext {
        @Size(max = 200, message = "页面路径过长")
        private String path;

        @Pattern(regexp = "^[a-z0-9-]{1,120}$", message = "设备 slug 格式无效")
        private String deviceSlug;

        @Size(max = 4, message = "对比设备最多 4 台")
        private List<Long> compareIds;
    }

}
