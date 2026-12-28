package com.example.backend;

import com.example.backend.service.ai.AiToolContext;
import com.example.backend.service.ai.AiWebSearchService;
import com.example.backend.service.ai.AiWebSearchTools;
import com.example.backend.vo.AiWebSourceVO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 AI 联网搜索服务的 HTML 解析、安全公网 URL 过滤以及工具开关与单轮调用配额控制。
 */
class AiWebSearchServiceTest {

    @Test
    void parsesDuckDuckGoResultsAndFiltersUnsafeUrls() {
        String sampleHtml = """
                <div class="result">
                  <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.ithome.com%2F0%2F842%2F727.htm&rut=abc">任天堂 <b>Switch 2</b> 正式发布</a>
                  <a class="result__snippet">日版 49980 日元起，港版 3450 港币 &amp; 支持 4K 输出。</a>
                </div>
                <div class="result">
                  <a class="result__a" href="//duckduckgo.com/l/?uddg=http%3A%2F%2F127.0.0.1%3A8080%2Fadmin">内网地址应当被拦截</a>
                  <a class="result__snippet">不应该放行内网链接</a>
                </div>
                <div class="result">
                  <a class="result__a" href="javascript:alert(1)">脚本链接应当被拦截</a>
                  <a class="result__snippet">不应该放行脚本链接</a>
                </div>
                <div class="result">
                  <a class="result__a" href="https://consumer.huawei.com/cn/phones/pura80-ultra/specs/">HUAWEI Pura 80 Ultra 规格参数</a>
                  <a class="result__snippet">支持 10 倍光学变焦与 100W 有线快充。</a>
                </div>
                """;

        AiWebSearchService service = new AiWebSearchService();
        List<AiWebSourceVO> results = service.parseDuckDuckGoHtml(sampleHtml, 5);

        assertEquals(2, results.size());
        assertEquals("https://www.ithome.com/0/842/727.htm", results.get(0).getUrl());
        assertEquals("ithome.com", results.get(0).getDomain());
        assertEquals("任天堂 Switch 2 正式发布", results.get(0).getTitle());
        assertTrue(results.get(0).getSnippet().contains("49980"));
        assertEquals("consumer.huawei.com", results.get(1).getDomain());
    }

    @Test
    void enforcesToggleAndPerTurnQuota() {
        AiToolContext disabledCtx = new AiToolContext(1L, "openai", false);
        AiWebSearchTools disabledTools = new AiWebSearchTools(disabledCtx, (q, k) -> List.of());
        Map<String, Object> blocked = disabledTools.webSearch("Switch 2", 3);
        assertEquals(Boolean.FALSE, blocked.get("found"));

        AiToolContext enabledCtx = new AiToolContext(1L, "openai", true);
        AiWebSearchTools enabledTools = new AiWebSearchTools(enabledCtx, (q, k) -> List.of(
                new AiWebSourceVO("结果-" + q, "https://example.com/" + q, "example.com", "摘要文本")
        ));

        assertEquals(Boolean.TRUE, enabledTools.webSearch("q1", 3).get("found"));
        assertEquals(Boolean.TRUE, enabledTools.webSearch("q2", 3).get("found"));
        // 第 3 次调用触发单轮配额上限保护
        assertEquals(Boolean.FALSE, enabledTools.webSearch("q3", 3).get("found"));
        assertEquals(2, enabledCtx.getWebSources().size());
    }

}
