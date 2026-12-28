package com.example.backend.service.ai;

import com.example.backend.vo.AiWebSourceVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 联网检索服务：
 * 当站内设备库与知识库未收录目标机型或最新动态时，向公网搜索入口发起只读查询并返回精简摘要与可核验来源。
 * 内置结果短时缓存、超时保护与严格公网 URL 白名单过滤，遇到不可用或风控响应时优雅降级为空结果。
 */
@Slf4j
@Service
public class AiWebSearchService {

    private static final String DDG_HTML_ENDPOINT = "https://html.duckduckgo.com/html/?q=";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(4);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(7);
    private static final long CACHE_TTL_MS = 5 * 60 * 1000L;
    private static final int CACHE_MAX_ENTRIES = 128;
    private static final int MAX_SNIPPET_CHARS = 220;

    private static final Pattern RESULT_LINK_RE = Pattern.compile(
            "class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern RESULT_SNIPPET_RE = Pattern.compile(
            "class=\"result__snippet\"[^>]*>(.*?)</(?:a|div)>", Pattern.DOTALL);
    private static final Pattern UDDG_PARAM_RE = Pattern.compile("(?:^|[?&])uddg=([^&]+)");
    private static final Pattern HTML_TAG_RE = Pattern.compile("<[^>]+>");
    private static final Pattern NUMERIC_ENTITY_RE = Pattern.compile("&#(\\d+);");
    private static final Pattern HEX_ENTITY_RE = Pattern.compile("&#x([0-9a-fA-F]+);");

    private record CacheEntry(List<AiWebSourceVO> results, long expireAtMs) {
    }

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final Map<String, CacheEntry> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > CACHE_MAX_ENTRIES;
                }
            }
    );

    /**
     * 执行一次联网关键词检索，返回最多 1~5 条经过公网 URL 校验的摘要结果。
     */
    public List<AiWebSourceVO> search(String rawQuery, int requestedLimit) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        String query = rawQuery.trim();
        if (query.length() > 160) {
            query = query.substring(0, 160);
        }
        int limit = Math.max(1, Math.min(5, requestedLimit));
        String cacheKey = query.toLowerCase(Locale.ROOT) + "|" + limit;

        CacheEntry cached = cache.get(cacheKey);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expireAtMs() > now) {
            return cached.results();
        }

        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(DDG_HTML_ENDPOINT + encoded))
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.7")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200 || response.body() == null || response.body().isBlank()) {
                log.warn("AI 联网搜索返回非 200 状态: status={} query={}", response.statusCode(), query);
                return List.of();
            }

            List<AiWebSourceVO> parsed = parseDuckDuckGoHtml(response.body(), limit);
            if (!parsed.isEmpty()) {
                cache.put(cacheKey, new CacheEntry(parsed, now + CACHE_TTL_MS));
            }
            return parsed;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.info("AI 联网搜索被中断: query={}", query);
            return List.of();
        } catch (Exception ex) {
            log.warn("AI 联网搜索请求异常: query={} reason={}", query, ex.getMessage());
            return List.of();
        }
    }

    /** 解析搜索结果 HTML，提取标题、解码后的真实公网链接与清洗后的摘要文本。 */
    public List<AiWebSourceVO> parseDuckDuckGoHtml(String html, int limit) {
        List<String[]> linkEntries = new ArrayList<>();
        Matcher linkMatcher = RESULT_LINK_RE.matcher(html);
        while (linkMatcher.find()) {
            linkEntries.add(new String[]{linkMatcher.group(1), linkMatcher.group(2)});
        }
        List<String> snippets = new ArrayList<>();
        Matcher snipMatcher = RESULT_SNIPPET_RE.matcher(html);
        while (snipMatcher.find()) {
            snippets.add(snipMatcher.group(1));
        }

        int count = Math.min(linkEntries.size(), snippets.size());
        List<AiWebSourceVO> results = new ArrayList<>();
        Set<String> seenUrls = new LinkedHashSet<>();

        for (int i = 0; i < count && results.size() < limit; i++) {
            String rawHref = unescapeHtml(linkEntries.get(i)[0]).trim();
            String resolvedUrl = resolveTargetUrl(rawHref);
            if (resolvedUrl == null || !seenUrls.add(resolvedUrl)) {
                continue;
            }
            String domain = extractSafePublicDomain(resolvedUrl);
            if (domain == null) {
                continue;
            }
            String title = cleanText(linkEntries.get(i)[1], 100);
            String snippet = cleanText(snippets.get(i), MAX_SNIPPET_CHARS);
            if (title.isBlank() || snippet.isBlank()) {
                continue;
            }
            results.add(new AiWebSourceVO(title, resolvedUrl, domain, snippet));
        }
        return Collections.unmodifiableList(results);
    }

    private String resolveTargetUrl(String href) {
        if (href == null || href.isBlank()) {
            return null;
        }
        String candidate = href;
        Matcher uddgMatcher = UDDG_PARAM_RE.matcher(href);
        if (uddgMatcher.find()) {
            try {
                candidate = URLDecoder.decode(uddgMatcher.group(1), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ex) {
                return null;
            }
        } else if (candidate.startsWith("//")) {
            candidate = "https:" + candidate;
        }
        if (!candidate.startsWith("http://") && !candidate.startsWith("https://")) {
            return null;
        }
        if (candidate.length() > 600) {
            return null;
        }
        return candidate;
    }

    /** 仅允许标准公网域名，阻止指向本机或内网保留段的链接透出给前端。 */
    private String extractSafePublicDomain(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || host.isBlank() || !host.contains(".")) {
                return null;
            }
            String lower = host.toLowerCase(Locale.ROOT);
            if ("localhost".equals(lower) || lower.endsWith(".local") || lower.endsWith(".internal")) {
                return null;
            }
            if (lower.matches("^[0-9.]+$") || lower.contains(":")) {
                InetAddress addr = InetAddress.getByName(lower);
                if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isSiteLocalAddress()
                        || addr.isLinkLocalAddress() || addr.isMulticastAddress()) {
                    return null;
                }
            }
            return lower.startsWith("www.") ? lower.substring(4) : lower;
        } catch (Exception ex) {
            return null;
        }
    }

    private String cleanText(String rawHtml, int maxChars) {
        if (rawHtml == null || rawHtml.isBlank()) {
            return "";
        }
        String stripped = HTML_TAG_RE.matcher(rawHtml).replaceAll("");
        String unescaped = unescapeHtml(stripped).replaceAll("\\s+", " ").trim();
        if (unescaped.length() > maxChars) {
            return unescaped.substring(0, maxChars - 1) + "…";
        }
        return unescaped;
    }

    private String unescapeHtml(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String out = input
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ");
        Matcher dec = NUMERIC_ENTITY_RE.matcher(out);
        StringBuilder sb = new StringBuilder();
        while (dec.find()) {
            try {
                int cp = Integer.parseInt(dec.group(1));
                dec.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception ignored) {
                dec.appendReplacement(sb, "");
            }
        }
        dec.appendTail(sb);
        out = sb.toString();

        Matcher hex = HEX_ENTITY_RE.matcher(out);
        StringBuilder sb2 = new StringBuilder();
        while (hex.find()) {
            try {
                int cp = Integer.parseInt(hex.group(1), 16);
                hex.appendReplacement(sb2, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception ignored) {
                hex.appendReplacement(sb2, "");
            }
        }
        hex.appendTail(sb2);
        return sb2.toString();
    }

}
