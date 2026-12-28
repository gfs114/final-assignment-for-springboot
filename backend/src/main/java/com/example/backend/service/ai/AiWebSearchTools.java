package com.example.backend.service.ai;

import com.example.backend.vo.AiWebSourceVO;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * AI 联网搜索工具集（按请求开关动态挂载）：
 * 仅在用户显式开启「联网搜索」开关时才暴露给大模型，避免关闭状态浪费工具上下文或误触发外网请求。
 */
public class AiWebSearchTools {

    private final AiToolContext context;
    private final BiFunction<String, Integer, List<AiWebSourceVO>> searcher;

    public AiWebSearchTools(
            AiToolContext context,
            BiFunction<String, Integer, List<AiWebSourceVO>> searcher) {
        this.context = context;
        this.searcher = searcher;
    }

    @Tool(description = "执行实时联网搜索，用于查询本站数据库与知识库中未收录的设备型号、最新发售日期、外部价格行情、行业新闻或第三方评测信息。本站已收录的在架机型参数仍必须优先使用站内查询工具。")
    public Map<String, Object> webSearch(
            @ToolParam(description = "简洁准确的搜索关键词，例如：Nintendo Switch 2 发售价格、华为 Pura 80 Ultra 参数") String query,
            @ToolParam(description = "返回结果条数 1~5，默认 4", required = false) Integer limit) {
        if (!context.isWebSearchEnabled()) {
            return Map.of(
                    "found", false,
                    "message", "当前未开启联网搜索，请提醒用户打开输入框旁的「联网搜索」开关"
            );
        }
        if (query == null || query.isBlank()) {
            return Map.of("found", false, "message", "搜索关键词不能为空");
        }
        if (!context.tryAcquireWebSearchQuota()) {
            return Map.of(
                    "found", false,
                    "message", "本轮对话联网检索次数已达上限，请结合已获取信息作答"
            );
        }
        int safeLimit = limit == null ? 4 : Math.max(1, Math.min(5, limit));
        List<AiWebSourceVO> hits = searcher.apply(query.trim(), safeLimit);
        if (hits == null || hits.isEmpty()) {
            return Map.of(
                    "found", false,
                    "query", query.trim(),
                    "message", "联网搜索暂未获取到有效结果，请如实告知用户无法核实该外部信息"
            );
        }

        context.recordWebSources(hits);
        List<Map<String, Object>> rows = new ArrayList<>(hits.size());
        for (AiWebSourceVO hit : hits) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("title", hit.getTitle());
            row.put("domain", hit.getDomain());
            row.put("url", hit.getUrl());
            row.put("snippet", hit.getSnippet());
            rows.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("query", query.trim());
        result.put("results", rows);
        return result;
    }

}
