package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.backend.config.AiProperties;
import com.example.backend.entity.AiKnowledgeDoc;
import com.example.backend.entity.Article;
import com.example.backend.mapper.AiKnowledgeDocMapper;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.vo.AdminKnowledgeSearchVO;
import com.example.backend.vo.AiRagRebuildVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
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
 * 混合 RAG 知识库实现：索引站内帮助文档、已发布文章（status=1, deleted=0）与后台启用的自定义知识文档。
 * 按生效引擎隔离向量模型（本地 Ollama 绝不调用在线 Embedding），支持两阶段预构建/审计后发布、
 * 磁盘索引签名校验复用与降级清理，且状态查询采用只读内存快照，绝不隐式触发全库重建。
 */
@Slf4j
@Service
public class AiKnowledgeServiceImpl implements AiKnowledgeService {

    private static final String MODE_HYBRID = "hybrid";
    private static final String MODE_KEYWORD = "keyword_fallback";
    private static final int MAX_CHUNK_CHARS = 500;
    private static final int CHUNK_OVERLAP_CHARS = 80;
    private static final Pattern WORD_PATTERN = Pattern.compile("[a-z0-9\\u4e00-\\u9fa5]+");

    private final ArticleMapper articleMapper;
    private final Optional<AiKnowledgeDocMapper> knowledgeDocMapper;
    private final AiProperties aiProperties;
    // 模型客户端和它的地址、模型名一起切换，避免构建中途读取了下一版配置。
    private record EmbeddingSource(Optional<EmbeddingModel> model, String name, String baseUrl) {}

    private volatile EmbeddingSource onlineSource;
    private volatile EmbeddingSource localSource;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 同一代的文档、任务序号、向量和时间一起发布，避免重建时读取到混合的新旧数据或被旧任务倒灌覆盖。
    private record Index(long version, long revision, long buildSeq, String provider, List<Document> documents, SimpleVectorStore store, LocalDateTime updatedAt) {
        String mode() {
            return store == null ? MODE_KEYWORD : MODE_HYBRID;
        }
    }

    private record ScoredDoc(Document doc, double score, String matchType) {}

    private final AtomicLong version = new AtomicLong();
    private final AtomicLong buildSequence = new AtomicLong();
    private final Map<String, Index> indexesByProvider = new ConcurrentHashMap<>();

    /** 兼容旧单测的四参构造：未装配自定义知识表 Mapper 时仅索引站内指南与已发布文章。 */
    public AiKnowledgeServiceImpl(
            ArticleMapper articleMapper,
            AiProperties aiProperties,
            @Qualifier("openAiEmbeddingModel") Optional<EmbeddingModel> openAiEmbeddingModel,
            @Qualifier("ollamaEmbeddingModel") Optional<EmbeddingModel> ollamaEmbeddingModel) {
        this(articleMapper, Optional.empty(), aiProperties, openAiEmbeddingModel, ollamaEmbeddingModel);
    }

    @Autowired
    public AiKnowledgeServiceImpl(
            ArticleMapper articleMapper,
            Optional<AiKnowledgeDocMapper> knowledgeDocMapper,
            AiProperties aiProperties,
            @Qualifier("openAiEmbeddingModel") Optional<EmbeddingModel> openAiEmbeddingModel,
            @Qualifier("ollamaEmbeddingModel") Optional<EmbeddingModel> ollamaEmbeddingModel) {
        this.articleMapper = articleMapper;
        this.knowledgeDocMapper = knowledgeDocMapper == null ? Optional.empty() : knowledgeDocMapper;
        this.aiProperties = aiProperties;
        bindEmbeddingSources(openAiEmbeddingModel, ollamaEmbeddingModel);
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
            List<ScoredDoc> scored = executeRetrieval(current, query.trim(), limit, provider);
            // 向量请求期间可能发生文章下架或知识文档停用，不返回已经失效的片段。
            if (isCurrent(current)) {
                return scored.stream().limit(limit).map(item -> toHit(item.doc())).toList();
            }
        }
        return List.of();
    }

    @Override
    public AdminKnowledgeSearchVO debugSearch(String query, int topK, String activeProvider) {
        String provider = normalizeProvider(activeProvider);
        if (query == null || query.isBlank()) {
            KnowledgeStatus status = getStatusSnapshot(provider);
            return new AdminKnowledgeSearchVO(status.ragMode(), provider, 0L, status.documentCount(), List.of());
        }
        int limit = Math.max(1, Math.min(8, topK));
        long start = System.currentTimeMillis();
        for (int attempt = 0; attempt < 2; attempt++) {
            Index current = currentIndex(provider);
            if (current == null) {
                return new AdminKnowledgeSearchVO(MODE_KEYWORD, provider, System.currentTimeMillis() - start, 0, List.of());
            }
            List<ScoredDoc> scored = executeRetrieval(current, query.trim(), limit, provider);
            if (isCurrent(current)) {
                List<AdminKnowledgeSearchVO.Hit> hits = scored.stream()
                        .limit(limit)
                        .map(this::toDebugHit)
                        .toList();
                return new AdminKnowledgeSearchVO(
                        current.mode(),
                        provider,
                        System.currentTimeMillis() - start,
                        current.documents().size(),
                        hits
                );
            }
        }
        return new AdminKnowledgeSearchVO(MODE_KEYWORD, provider, System.currentTimeMillis() - start, 0, List.of());
    }

    private List<ScoredDoc> executeRetrieval(Index current, String trimmedQuery, int limit, String provider) {
        List<Map.Entry<Document, Integer>> keywordRanked = keywordSearchScored(current.documents(), trimmedQuery, limit * 2);
        if (current.store() != null && !Thread.currentThread().isInterrupted()) {
            try {
                List<Document> vectors = current.store().similaritySearch(SearchRequest.builder()
                        .query(trimmedQuery).topK(limit * 2).build());
                return mergeRanksWithMeta(keywordRanked, vectors);
            } catch (Exception ex) {
                log.warn("向量检索异常（provider={}），本次仅使用关键词检索", provider);
            }
        }
        return keywordRanked.stream()
                .map(entry -> new ScoredDoc(entry.getKey(), entry.getValue().doubleValue(), "KEYWORD"))
                .toList();
    }

    // 两种分数的量纲不同，按倒数排名融合（RRF），同时记录来源通道供后台召回测试展示。
    private List<ScoredDoc> mergeRanksWithMeta(List<Map.Entry<Document, Integer>> keywords, List<Document> vectors) {
        Map<String, Document> docs = new LinkedHashMap<>();
        Map<String, Double> scores = new LinkedHashMap<>();
        Set<String> keywordIds = new LinkedHashSet<>();
        Set<String> vectorIds = new LinkedHashSet<>();

        for (int i = 0; i < keywords.size(); i++) {
            Document doc = keywords.get(i).getKey();
            docs.putIfAbsent(doc.getId(), doc);
            keywordIds.add(doc.getId());
            scores.merge(doc.getId(), 1.0 / (61 + i), Double::sum);
        }
        for (int i = 0; i < vectors.size(); i++) {
            Document doc = vectors.get(i);
            docs.putIfAbsent(doc.getId(), doc);
            vectorIds.add(doc.getId());
            scores.merge(doc.getId(), 1.0 / (61 + i), Double::sum);
        }
        return docs.values().stream()
                .sorted(Comparator.comparingDouble((Document doc) -> scores.get(doc.getId())).reversed())
                .map(doc -> {
                    String id = doc.getId();
                    boolean inKeyword = keywordIds.contains(id);
                    boolean inVector = vectorIds.contains(id);
                    String matchType = (inKeyword && inVector) ? "HYBRID" : (inVector ? "VECTOR" : "KEYWORD");
                    double rounded = Math.round(scores.get(id) * 10000.0) / 10000.0;
                    return new ScoredDoc(doc, rounded, matchType);
                })
                .toList();
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public void advanceContentVersion() {
        if (knowledgeDocMapper.orElseThrow().advanceRevision() != 1) {
            throw new IllegalStateException("未初始化知识库共享版本");
        }
    }

    private long sharedRevision() {
        return knowledgeDocMapper.map(AiKnowledgeDocMapper::currentRevision).orElse(0L);
    }

    // 本地代次处理模型热切换，共享版本负责其他节点发布、下架和修改的内容。
    private boolean isCurrent(Index index) {
        return index.version() == version.get() && index.revision() == sharedRevision();
    }

    @Override
    public void invalidateIndex() {
        version.incrementAndGet();
    }

    @Override
    public synchronized void refreshEmbeddingModels(Optional<EmbeddingModel> nextOpenAi,
                                                    Optional<EmbeddingModel> nextOllama) {
        bindEmbeddingSources(nextOpenAi, nextOllama);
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
            boolean fresh = isCurrent(existing);
            return new KnowledgeStatus(existing.mode(), existing.documents().size(), existing.updatedAt(), fresh);
        }
        // 未初始化时不访问数据库与 Embedding 服务，仅返回按当前引擎配置推导的预期模式。
        String expectedMode = embeddingSource(provider).model().isPresent() ? MODE_HYBRID : MODE_KEYWORD;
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
        if (current != null && isCurrent(current)) {
            return current;
        }
        synchronized (this) {
            // 首次初始化或失效期间若并发修改文章或知识文档导致过期发布被拒绝，有限次重试构建最新版本。
            for (int attempt = 0; attempt < 3; attempt++) {
                Index latest = indexesByProvider.get(provider);
                if (latest != null && isCurrent(latest)) {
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
        long revision = sharedRevision();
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

        List<AiKnowledgeDoc> enabledKnowledgeDocs = loadEnabledKnowledgeDocs();
        for (AiKnowledgeDoc doc : enabledKnowledgeDocs) {
            builtDocs.addAll(chunkKnowledgeDoc(doc));
        }

        SimpleVectorStore store = null;
        boolean loadedFromDisk = false;
        EmbeddingSource source = embeddingSource(provider);
        EmbeddingModel activeEmbedding = source.model().orElse(null);
        String embeddingModelName = source.name();
        String signature = "";
        if (activeEmbedding != null && !builtDocs.isEmpty()) {
            signature = computeSignature(provider, source, builtDocs);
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
        Index built = new Index(generation, revision, seq, provider, List.copyOf(builtDocs), store, now);
        AiRagRebuildVO summary = new AiRagRebuildVO(
                built.mode(), builtDocs.size(), publishedArticles.size(),
                System.currentTimeMillis() - start, now, true, "PUBLISHED", enabledKnowledgeDocs.size()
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
                    // 发布前统一校验代次与构建序号，过期任务禁止替换内存、写盘或删除新任务的向量文件。
                    long currentGen = version.get();
                    Index current = indexesByProvider.get(provider);
                    boolean staleGen = generation != currentGen || revision != sharedRevision();
                    boolean superseded = current != null && (current.version() > generation
                            || (current.version() == generation && current.buildSeq() >= seq));
                    if (staleGen || superseded) {
                        log.info("跳过过期知识库索引发布 (provider={}, gen={}/{}, seq={})", provider, generation, currentGen, seq);
                        return false;
                    }
                    if (finalStore == null) {
                        // 降级为关键词检索模式时清除旧向量文件，避免磁盘继续残留已下架或已停用文档。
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

    private List<AiKnowledgeDoc> loadEnabledKnowledgeDocs() {
        if (knowledgeDocMapper.isEmpty()) {
            return List.of();
        }
        try {
            List<AiKnowledgeDoc> docs = knowledgeDocMapper.get().selectList(new LambdaQueryWrapper<AiKnowledgeDoc>()
                    .eq(AiKnowledgeDoc::getEnabled, 1)
                    .orderByDesc(AiKnowledgeDoc::getUpdatedAt));
            return docs == null ? List.of() : docs;
        } catch (Exception ex) {
            // 兼容尚未执行增量建表脚本的旧数据库，降级跳过自定义知识表而不阻塞主对话。
            log.warn("读取自定义知识文档表失败，本次跳过自定义知识文档: {}", ex.getMessage());
            return List.of();
        }
    }

    /** 估算单篇自定义知识文档经按节/段落切分后的切片数量，与实际入库切片算法完全一致。 */
    public static int estimateKnowledgeChunkCount(String content) {
        return splitMarkdownWithOverlap(content).size();
    }

    /**
     * 按 Markdown 二级标题与自然段落边界切分自定义知识文档，超长段落采用重叠窗口平滑切分，避免语义拦腰截断。
     */
    private static List<String> splitMarkdownWithOverlap(String rawContent) {
        List<String> chunks = new ArrayList<>();
        if (rawContent == null || rawContent.isBlank()) {
            return chunks;
        }
        String normalized = rawContent.replace("\r\n", "\n").replace('\r', '\n').trim();
        String[] sections = normalized.split("(?m)(?=^##\\s+)", -1);
        for (String section : sections) {
            String trimmed = section.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() <= MAX_CHUNK_CHARS) {
                chunks.add(trimmed);
                continue;
            }
            int start = 0;
            while (start < trimmed.length()) {
                int maxEnd = Math.min(trimmed.length(), start + MAX_CHUNK_CHARS);
                int end = maxEnd;
                if (maxEnd < trimmed.length()) {
                    // 优先在换行或中文句号/分号处断句，保持每段切片语义完整。
                    int preferredBreak = findSentenceBreak(trimmed, start + (MAX_CHUNK_CHARS / 2), maxEnd);
                    if (preferredBreak > start) {
                        end = preferredBreak;
                    }
                }
                String piece = trimmed.substring(start, end).trim();
                if (!piece.isEmpty()) {
                    chunks.add(piece);
                }
                if (end >= trimmed.length()) {
                    break;
                }
                start = Math.max(start + 1, end - CHUNK_OVERLAP_CHARS);
            }
        }
        return chunks;
    }

    private static int findSentenceBreak(String text, int minPos, int maxPos) {
        int newline = text.lastIndexOf('\n', maxPos);
        if (newline >= minPos) {
            return newline + 1;
        }
        for (int i = maxPos - 1; i >= minPos; i--) {
            char c = text.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '；' || c == '.') {
                return i + 1;
            }
        }
        return -1;
    }

    private List<Document> chunkKnowledgeDoc(AiKnowledgeDoc doc) {
        List<Document> result = new ArrayList<>();
        String title = doc.getTitle() == null || doc.getTitle().isBlank() ? "未命名知识文档" : doc.getTitle().trim();
        String category = doc.getCategory() == null || doc.getCategory().isBlank()
                ? AiKnowledgeDoc.CATEGORY_CUSTOM
                : doc.getCategory().trim();
        String categoryLabel = AiKnowledgeDoc.categoryLabel(category);
        String tags = doc.getTags() == null ? "" : doc.getTags().trim();
        List<String> pieces = splitMarkdownWithOverlap(doc.getContent());
        if (pieces.isEmpty()) {
            pieces = List.of(title);
        }
        int chunkIdx = 0;
        for (String piece : pieces) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("sourceType", "knowledge");
            meta.put("docId", doc.getId());
            meta.put("category", category);
            meta.put("title", title);
            // 前台用户点击引用链接导向站内公开浏览页，避免跳转管理员受限路由触发 403。
            meta.put("url", "/devices");
            StringBuilder text = new StringBuilder();
            text.append("【知识库·").append(categoryLabel).append("】").append(title);
            if (!tags.isEmpty()) {
                text.append("\n关键词：").append(tags);
            }
            text.append('\n').append(piece);
            result.add(new Document("knowledge:" + doc.getId() + ":" + (chunkIdx++), text.toString(), meta));
        }
        return result;
    }

    /**
     * 严格按生效引擎选择对应向量模型：本地 Ollama 模式绝不调用在线 Embedding API。
     */
    private EmbeddingSource embeddingSource(String provider) {
        return AiProviderService.PROVIDER_OLLAMA.equals(provider) ? localSource : onlineSource;
    }

    private void bindEmbeddingSources(Optional<EmbeddingModel> online, Optional<EmbeddingModel> local) {
        var openai = aiProperties.getOpenai();
        var ollama = aiProperties.getOllama();
        onlineSource = sourceOf(online, openai.getEmbeddingModel(), openai.getBaseUrl());
        localSource = sourceOf(local, ollama.getEmbeddingModel(), ollama.getBaseUrl());
    }

    private EmbeddingSource sourceOf(Optional<EmbeddingModel> model, String name, String baseUrl) {
        return new EmbeddingSource(model == null ? Optional.empty() : model,
                name == null ? "" : name.trim(),
                baseUrl == null ? "" : baseUrl.trim().replaceFirst("/+$", ""));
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

    private String computeSignature(String provider, EmbeddingSource source, List<Document> docs) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            // 同名模型可能由不同服务提供，地址只参加摘要计算，不写入索引元数据。
            digest.update((provider + "\n" + source.baseUrl() + "\n" + source.name() + "\n"
                    + docs.size() + "\n").getBytes(StandardCharsets.UTF_8));
            for (Document doc : docs) {
                Map<String, Object> meta = doc.getMetadata();
                String line = String.valueOf(meta.getOrDefault("url", "")) + "|"
                        + String.valueOf(meta.getOrDefault("title", "")) + "|"
                        + (doc.getText() == null ? "" : doc.getText()) + "\n";
                digest.update(line.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法生成知识库索引签名", ex);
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
                meta.put("category", "SITE_GUIDE");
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
                meta.put("category", "ARTICLE");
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

    private List<Map.Entry<Document, Integer>> keywordSearchScored(List<Document> snapshot, String query, int topK) {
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
        return scored.stream().limit(topK).toList();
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

    private AdminKnowledgeSearchVO.Hit toDebugHit(ScoredDoc scored) {
        Document doc = scored.doc();
        Map<String, Object> meta = doc.getMetadata();
        return new AdminKnowledgeSearchVO.Hit(
                String.valueOf(meta.getOrDefault("title", "站内知识")),
                String.valueOf(meta.getOrDefault("sourceType", "guide")),
                String.valueOf(meta.getOrDefault("category", "")),
                String.valueOf(meta.getOrDefault("url", "/devices")),
                doc.getText() == null ? "" : doc.getText(),
                scored.score(),
                scored.matchType()
        );
    }

}
