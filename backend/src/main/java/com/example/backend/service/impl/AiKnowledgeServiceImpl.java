package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.backend.config.AiProperties;
import com.example.backend.entity.Article;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.vo.AiRagRebuildVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 混合 RAG 知识库实现：仅索引已发布文章（status=1, deleted=0）与站内帮助文档。
 * 按生效引擎隔离向量模型（本地 Ollama 绝不调用在线 Embedding），支持两阶段预构建/审计后发布、
 * 磁盘索引签名校验复用与降级清理，且状态查询采用只读内存快照，绝不隐式触发全库重建。
 */
@Slf4j
@Service
public class AiKnowledgeServiceImpl implements AiKnowledgeService {

    private static final String MODE_HYBRID = "hybrid";
    private static final String MODE_KEYWORD = "keyword_fallback";
    private static final int MAX_CHUNK_CHARS = 500;
    private static final Pattern WORD_PATTERN = Pattern.compile("[a-z0-9\\u4e00-\\u9fa5]+");

    private final ArticleMapper articleMapper;
    private final AiProperties aiProperties;
    private volatile Optional<EmbeddingModel> openAiEmbeddingModel;
    private volatile Optional<EmbeddingModel> ollamaEmbeddingModel;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 同一代的文档、任务序号、向量和时间一起发布，避免重建时读取到混合的新旧数据或被旧任务倒灌覆盖。
    private record Index(long version, long buildSeq, String provider, List<Document> documents, SimpleVectorStore store, LocalDateTime updatedAt) {
        String mode() {
            return store == null ? MODE_KEYWORD : MODE_HYBRID;
        }
    }

    private final AtomicLong version = new AtomicLong();
    private final AtomicLong buildSequence = new AtomicLong();
    private final Map<String, Index> indexesByProvider = new ConcurrentHashMap<>();

    public AiKnowledgeServiceImpl(
            ArticleMapper articleMapper,
            AiProperties aiProperties,
            @Qualifier("openAiEmbeddingModel") Optional<EmbeddingModel> openAiEmbeddingModel,
            @Qualifier("ollamaEmbeddingModel") Optional<EmbeddingModel> ollamaEmbeddingModel) {
        this.articleMapper = articleMapper;
        this.aiProperties = aiProperties;
        this.openAiEmbeddingModel = openAiEmbeddingModel;
        this.ollamaEmbeddingModel = ollamaEmbeddingModel;
    }

    @Override
    public List<KnowledgeHit> search(String query, int topK) {
        return search(query, topK, defaultProvider());
    }

    @Override
    public List<KnowledgeHit> search(String query, int topK, String activeProvider) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String provider = normalizeProvider(activeProvider);
        int limit = Math.max(1, Math.min(8, topK));
        for (int attempt = 0; attempt < 2; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                return List.of();
            }
            Index current = currentIndex(provider);
            if (current == null) {
                return List.of();
            }
            List<Document> keywords = keywordSearch(current.documents(), query.trim(), limit * 2);
            List<Document> results = keywords;
            if (current.store() != null && !Thread.currentThread().isInterrupted()) {
                try {
                    List<Document> vectors = current.store().similaritySearch(SearchRequest.builder()
                            .query(query.trim()).topK(limit * 2).build());
                    results = mergeRanks(keywords, vectors);
                } catch (Exception ex) {
                    log.warn("向量检索异常（provider={}），本次仅使用关键词检索", provider);
                }
            }
            // 向量请求期间可能发生下架或删除，不返回已经失效的文章片段。
            if (version.get() == current.version()) {
                return results.stream().limit(limit).map(this::toHit).toList();
            }
        }
        return List.of();
    }

    // 两种分数的量纲不同，按倒数排名融合，同一片段只展示一次。
    private List<Document> mergeRanks(List<Document> keywords, List<Document> vectors) {
        Map<String, Document> docs = new LinkedHashMap<>();
        Map<String, Double> scores = new LinkedHashMap<>();
        for (List<Document> ranked : List.of(keywords, vectors)) {
            for (int i = 0; i < ranked.size(); i++) {
                Document doc = ranked.get(i);
                docs.putIfAbsent(doc.getId(), doc);
                scores.merge(doc.getId(), 1.0 / (61 + i), Double::sum);
            }
        }
        return docs.values().stream()
                .sorted(Comparator.comparingDouble((Document doc) -> scores.get(doc.getId())).reversed())
                .toList();
    }

    @Override
    public void invalidateIndex() {
        version.incrementAndGet();
    }

    @Override
    public synchronized void refreshEmbeddingModels(Optional<EmbeddingModel> nextOpenAi,
                                                    Optional<EmbeddingModel> nextOllama) {
        this.openAiEmbeddingModel = nextOpenAi == null ? Optional.empty() : nextOpenAi;
        this.ollamaEmbeddingModel = nextOllama == null ? Optional.empty() : nextOllama;
        this.indexesByProvider.clear();
        this.version.incrementAndGet();
    }

    @Override
    public PreparedIndex prepareRebuild(String activeProvider) {
        return buildPrepared(normalizeProvider(activeProvider), true);
    }

    @Override
    public AiRagRebuildVO rebuildIndex() {
        return rebuildIndex(defaultProvider());
    }

    @Override
    public AiRagRebuildVO rebuildIndex(String activeProvider) {
        PreparedIndex prepared = prepareRebuild(activeProvider);
        prepared.publish();
        return prepared.summary();
    }

    @Override
    public KnowledgeStatus getStatusSnapshot(String activeProvider) {
        String provider = normalizeProvider(activeProvider);
        Index existing = indexesByProvider.get(provider);
        if (existing != null) {
            boolean fresh = existing.version() == version.get();
            return new KnowledgeStatus(existing.mode(), existing.documents().size(), existing.updatedAt(), fresh);
        }
        // 未初始化时不访问数据库与 Embedding 服务，仅返回按当前引擎配置推导的预期模式。
        String expectedMode = resolveEmbeddingModel(provider).isPresent() ? MODE_HYBRID : MODE_KEYWORD;
        return new KnowledgeStatus(expectedMode, 0, null, false);
    }

    @Override
    public String getRagMode() {
        return getStatusSnapshot(defaultProvider()).ragMode();
    }

    @Override
    public int getDocumentCount() {
        return getStatusSnapshot(defaultProvider()).documentCount();
    }

    @Override
    public LocalDateTime getUpdatedAt() {
        return getStatusSnapshot(defaultProvider()).updatedAt();
    }

    private Index currentIndex(String provider) {
        Index current = indexesByProvider.get(provider);
        if (current != null && current.version() == version.get()) {
            return current;
        }
        synchronized (this) {
            // 首次初始化或失效期间若并发修改文章导致过期发布被拒绝，有限次重试构建最新版本，避免返回 null 引发空指针。
            for (int attempt = 0; attempt < 3; attempt++) {
                Index latest = indexesByProvider.get(provider);
                if (latest != null && latest.version() == version.get()) {
                    return latest;
                }
                PreparedIndex prepared = buildPrepared(provider, false);
                if (prepared.publish()) {
                    Index published = indexesByProvider.get(provider);
                    if (published != null) {
                        return published;
                    }
                }
            }
            return indexesByProvider.get(provider);
        }
    }

    /**
     * 第一阶段构建索引：仅在内存中准备切片与向量库，不改动线上生效内存与磁盘文件，
     * 直到调用 publish() 才原子发布或清理旧文件，保证审计日志失败时不留下半生效状态。
     */
    private PreparedIndex buildPrepared(String provider, boolean forceRebuild) {
        long generation = version.get();
        long seq = buildSequence.incrementAndGet();
        long start = System.currentTimeMillis();
        List<Document> builtDocs = new ArrayList<>();
        builtDocs.addAll(loadSiteGuideChunks());

        List<Article> publishedArticles = articleMapper.selectList(new LambdaQueryWrapper<Article>()
                .eq(Article::getStatus, 1)
                .orderByDesc(Article::getUpdatedAt));
        for (Article article : publishedArticles) {
            builtDocs.addAll(chunkArticle(article));
        }

        SimpleVectorStore store = null;
        boolean loadedFromDisk = false;
        EmbeddingModel activeEmbedding = resolveEmbeddingModel(provider).orElse(null);
        String embeddingModelName = resolveEmbeddingModelName(provider);
        String signature = "";
        if (activeEmbedding != null && !builtDocs.isEmpty()) {
            signature = computeSignature(provider, embeddingModelName, builtDocs);
            if (!forceRebuild) {
                store = tryLoadPersistedVectorStore(provider, activeEmbedding, signature);
                loadedFromDisk = store != null;
            }
            if (store == null) {
                try {
                    store = SimpleVectorStore.builder(activeEmbedding).build();
                    store.add(builtDocs);
                } catch (Exception ex) {
                    log.warn("构建向量索引失败（provider={}），自动切换为关键词检索模式", provider);
                    store = null;
                }
            }
        }

        LocalDateTime now = LocalDateTime.now();
        Index built = new Index(generation, seq, provider, List.copyOf(builtDocs), store, now);
        AiRagRebuildVO summary = new AiRagRebuildVO(
                built.mode(), builtDocs.size(), publishedArticles.size(),
                System.currentTimeMillis() - start, now
        );
        final SimpleVectorStore finalStore = store;
        final boolean shouldPersist = finalStore != null && !loadedFromDisk;
        final String finalSignature = signature;

        return new PreparedIndex() {
            @Override
            public AiRagRebuildVO summary() {
                return summary;
            }

            @Override
            public boolean publish() {
                synchronized (AiKnowledgeServiceImpl.this) {
                    // 发布前统一校验文章代次与构建序号，过期任务禁止替换内存、写盘或删除新任务的向量文件。
                    long currentGen = version.get();
                    Index current = indexesByProvider.get(provider);
                    boolean staleGen = generation != currentGen;
                    boolean superseded = current != null && (current.version() > generation
                            || (current.version() == generation && current.buildSeq() >= seq));
                    if (staleGen || superseded) {
                        log.info("跳过过期知识库索引发布 (provider={}, gen={}/{}, seq={})", provider, generation, currentGen, seq);
                        return false;
                    }
                    if (finalStore == null) {
                        // 降级为关键词检索模式时清除旧向量文件，避免磁盘继续残留已下架或已删除文章。
                        deleteStaleVectorFiles(provider);
                    } else if (shouldPersist) {
                        persistVectorStore(provider, finalStore, embeddingModelName, finalSignature);
                    }
                    indexesByProvider.put(provider, built);
                    return true;
                }
            }
        };
    }

    /**
     * 严格按生效引擎选择对应向量模型：本地 Ollama 模式绝不调用在线 Embedding API。
     */
    private Optional<EmbeddingModel> resolveEmbeddingModel(String provider) {
        if (AiProviderService.PROVIDER_OLLAMA.equals(provider)) {
            return ollamaEmbeddingModel;
        }
        return openAiEmbeddingModel;
    }

    private String resolveEmbeddingModelName(String provider) {
        if (AiProviderService.PROVIDER_OLLAMA.equals(provider)) {
            String model = aiProperties.getOllama() != null ? aiProperties.getOllama().getEmbeddingModel() : "";
            return model == null ? "" : model.trim();
        }
        String model = aiProperties.getOpenai() != null ? aiProperties.getOpenai().getEmbeddingModel() : "";
        return model == null ? "" : model.trim();
    }

    private SimpleVectorStore tryLoadPersistedVectorStore(String provider, EmbeddingModel embeddingModel, String expectedSignature) {
        Path vectorPath = resolveVectorPath(provider);
        Path metaPath = resolveMetaPath(vectorPath);
        if (!Files.isRegularFile(vectorPath) || !Files.isRegularFile(metaPath)) {
            return null;
        }
        try {
            var metaNode = objectMapper.readTree(Files.readString(metaPath, StandardCharsets.UTF_8));
            String savedProvider = metaNode.path("provider").asText("");
            String savedSignature = metaNode.path("signature").asText("");
            if (!provider.equals(savedProvider) || !expectedSignature.equals(savedSignature)) {
                return null;
            }
            SimpleVectorStore loaded = SimpleVectorStore.builder(embeddingModel).build();
            loaded.load(vectorPath.toFile());
            log.info("已复用本地持久化向量索引 (provider={})", provider);
            return loaded;
        } catch (Exception ex) {
            log.warn("加载持久化向量索引失败，将重新构建 (provider={}): {}", provider, ex.getMessage());
            return null;
        }
    }

    private void persistVectorStore(String provider, SimpleVectorStore store, String embeddingModelName, String signature) {
        try {
            Path vectorPath = resolveVectorPath(provider);
            Path metaPath = resolveMetaPath(vectorPath);
            if (vectorPath.getParent() != null) {
                Files.createDirectories(vectorPath.getParent());
            }
            store.save(new File(vectorPath.toString()));
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("provider", provider);
            meta.put("embeddingModel", embeddingModelName);
            meta.put("signature", signature);
            Files.writeString(metaPath, objectMapper.writeValueAsString(meta), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            log.warn("向量索引落盘失败（不影响内存检索）: {}", ex.getMessage());
        }
    }

    private void deleteStaleVectorFiles(String provider) {
        try {
            Path vectorPath = resolveVectorPath(provider);
            Path metaPath = resolveMetaPath(vectorPath);
            Files.deleteIfExists(vectorPath);
            Files.deleteIfExists(metaPath);
        } catch (Exception ex) {
            log.debug("清理旧向量索引文件失败: {}", ex.getMessage());
        }
    }

    private Path resolveVectorPath(String provider) {
        Path base = Path.of(aiProperties.getVectorStorePath()).toAbsolutePath();
        if (!AiProviderService.PROVIDER_OLLAMA.equals(provider)) {
            return base;
        }
        String fileName = base.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String ollamaName = dot > 0
                ? fileName.substring(0, dot) + "-ollama" + fileName.substring(dot)
                : fileName + "-ollama";
        return base.resolveSibling(ollamaName);
    }

    private Path resolveMetaPath(Path vectorPath) {
        return vectorPath.resolveSibling(vectorPath.getFileName().toString() + ".meta.json");
    }

    private String computeSignature(String provider, String embeddingModelName, List<Document> docs) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((provider + "|" + embeddingModelName + "|" + docs.size() + "\n").getBytes(StandardCharsets.UTF_8));
            for (Document doc : docs) {
                Map<String, Object> meta = doc.getMetadata();
                String line = String.valueOf(meta.getOrDefault("url", "")) + "|"
                        + String.valueOf(meta.getOrDefault("title", "")) + "|"
                        + (doc.getText() == null ? "" : doc.getText()) + "\n";
                digest.update(line.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception ex) {
            return String.valueOf(docs.size());
        }
    }

    private String defaultProvider() {
        return normalizeProvider(aiProperties.getDefaultProvider());
    }

    private String normalizeProvider(String provider) {
        if (provider != null && AiProviderService.PROVIDER_OLLAMA.equalsIgnoreCase(provider.trim())) {
            return AiProviderService.PROVIDER_OLLAMA;
        }
        return AiProviderService.PROVIDER_OPENAI;
    }

    private List<Document> loadSiteGuideChunks() {
        List<Document> result = new ArrayList<>();
        try {
            ClassPathResource resource = new ClassPathResource("ai/site-guide.md");
            if (!resource.exists()) {
                return result;
            }
            String text = new String(resource.getContentAsByteArray(), StandardCharsets.UTF_8);
            String[] sections = text.split("(?m)(?=^##\\s+)", -1);
            int chunkIdx = 0;
            for (String section : sections) {
                String trimmed = section.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                String firstLine = trimmed.lines().findFirst().orElse("站点说明").replaceFirst("^#+\\s*", "").trim();
                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("sourceType", "guide");
                meta.put("title", firstLine);
                meta.put("url", "/devices");
                result.add(new Document("guide:" + (chunkIdx++), trimmed, meta));
            }
        } catch (Exception ex) {
            log.warn("加载站内说明文档失败: {}", ex.getMessage());
        }
        return result;
    }

    private List<Document> chunkArticle(Article article) {
        List<Document> result = new ArrayList<>();
        String title = article.getTitle() == null ? "未命名文章" : article.getTitle().trim();
        String summary = article.getSummary() == null ? "" : article.getSummary().trim();
        String body = article.getContent() == null ? "" : article.getContent().trim();
        String fullText = (summary.isEmpty() ? body : summary + "\n" + body).trim();
        if (fullText.isEmpty()) {
            fullText = title;
        }
        int start = 0;
        int chunkIdx = 0;
        while (start < fullText.length()) {
            int end = Math.min(fullText.length(), start + MAX_CHUNK_CHARS);
            String snippet = fullText.substring(start, end).trim();
            if (!snippet.isEmpty()) {
                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("sourceType", "article");
                meta.put("articleId", article.getId());
                meta.put("title", title);
                meta.put("url", "/article/" + article.getId());
                String docId = "article:" + article.getId() + ":" + (chunkIdx++);
                result.add(new Document(docId, "【文章】" + title + "\n" + snippet, meta));
            }
            start = end;
        }
        return result;
    }

    private List<Document> keywordSearch(List<Document> snapshot, String query, int topK) {
        if (snapshot.isEmpty()) {
            return List.of();
        }
        Set<String> tokens = extractSearchTokens(query);
        String lowerQuery = query.toLowerCase(Locale.ROOT);

        List<Map.Entry<Document, Integer>> scored = new ArrayList<>();
        for (Document doc : snapshot) {
            String text = doc.getText() == null ? "" : doc.getText().toLowerCase(Locale.ROOT);
            String title = String.valueOf(doc.getMetadata().getOrDefault("title", "")).toLowerCase(Locale.ROOT);
            int score = 0;
            if (text.contains(lowerQuery)) {
                score += 8;
            }
            if (title.contains(lowerQuery)) {
                score += 10;
            }
            for (String token : tokens) {
                if (title.contains(token)) {
                    score += 4;
                }
                if (text.contains(token)) {
                    score += 2;
                }
            }
            if (score > 0) {
                scored.add(Map.entry(doc, score));
            }
        }
        scored.sort(Comparator.<Map.Entry<Document, Integer>>comparingInt(Map.Entry::getValue).reversed());
        return scored.stream()
                .limit(topK)
                .map(Map.Entry::getKey)
                .toList();
    }

    private Set<String> extractSearchTokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = WORD_PATTERN.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String segment = matcher.group();
            if (segment.length() >= 2) {
                tokens.add(segment);
            }
            // 对中文短语生成 2-gram 切片，避免未装分词器时无法命中长词。
            if (segment.codePoints().anyMatch(cp -> cp >= 0x4E00 && cp <= 0x9FA5) && segment.length() > 2) {
                for (int i = 0; i < segment.length() - 1; i++) {
                    tokens.add(segment.substring(i, i + 2));
                }
            }
        }
        return tokens;
    }

    private KnowledgeHit toHit(Document doc) {
        Map<String, Object> meta = doc.getMetadata();
        return new KnowledgeHit(
                String.valueOf(meta.getOrDefault("title", "站内知识")),
                String.valueOf(meta.getOrDefault("sourceType", "guide")),
                String.valueOf(meta.getOrDefault("url", "/devices")),
                doc.getText() == null ? "" : doc.getText()
        );
    }

}
