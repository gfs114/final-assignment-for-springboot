package com.example.backend;

import com.example.backend.common.PageVO;
import com.example.backend.config.AiConfig;
import com.example.backend.config.AiProperties;
import com.example.backend.dto.AiChatRequestDTO;
import com.example.backend.dto.AiConfigUpdateDTO;
import com.example.backend.dto.AiConnectionTestDTO;
import com.example.backend.dto.AiModelListRequestDTO;
import com.example.backend.dto.DevicePageQueryDTO;
import com.example.backend.entity.AiRuntimeConfig;
import com.example.backend.entity.Article;
import com.example.backend.entity.Device;
import com.example.backend.entity.User;
import com.example.backend.entity.UserFavorite;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.AiAuditLogMapper;
import com.example.backend.mapper.AiRuntimeConfigMapper;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.mapper.DeviceCorrectionMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.UserFavoriteMapper;
import com.example.backend.mapper.UserMapper;
import com.example.backend.model.AiMemoryMessage;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiMemoryService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.service.ai.AiRateLimiter;
import com.example.backend.service.ai.AiSiteTools;
import com.example.backend.service.ai.AiToolContext;
import com.example.backend.service.impl.AiChatServiceImpl;
import com.example.backend.service.impl.AiKnowledgeServiceImpl;
import com.example.backend.service.impl.AiProviderServiceImpl;
import com.example.backend.service.impl.AiConfigTransactionService;
import com.example.backend.service.impl.RedisAiMemoryServiceImpl;
import com.example.backend.util.AiSecretCipher;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.AiAdminConfigVO;
import com.example.backend.vo.AiAuditLogVO;
import com.example.backend.vo.AiConnectionTestVO;
import com.example.backend.vo.AiModelListVO;
import com.example.backend.vo.AiRagRebuildVO;
import com.example.backend.vo.BrandTreeVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailVO;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 纯离线单元测试（所有磁盘向量索引严格隔离至 @TempDir）：
 * 验证 Redis 记忆按引擎隔离与滑窗、限流、混合 RAG 懒加载/并发发布防倒灌/持久化/引擎隔离、
 * 双引擎原子快照+首次/重试统一 CAS 与审计回滚一致性、零敏感权限工具排序/去空格去品牌匹配/歧义拦截/三级品牌树、
 * 以及排队期间引擎固定、清空会话拦截与初始/Tool Calling 双路径 RAG 取消保护。
 */
@ExtendWith(MockitoExtension.class)
class AiAssistantUnitTest {

    @TempDir
    Path tempDir;

    @Mock private RedisUtils redisUtils;
    @Mock private ArticleMapper articleMapper;
    @Mock private AiKnowledgeService knowledgeService;
    @Mock private UserService userService;
    @Mock private AiAuditLogMapper auditLogMapper;
    @Mock private ChatModel openAiChatModel;
    @Mock private ChatModel ollamaChatModel;
    @Mock private DeviceService deviceService;
    @Mock private DeviceMapper deviceMapper;
    @Mock private BrandService brandService;
    @Mock private UserFavoriteMapper favoriteMapper;
    @Mock private DeviceCorrectionMapper correctionMapper;
    @Mock private UserMapper userMapper;

    private AiProperties properties;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.setMemoryMaxMessages(4);
        properties.setMemoryTtlMinutes(120L);
        properties.setRateLimitPerMinute(2);
        // 所有单元测试统一使用临时目录，绝不触碰项目默认 storage/ai/vector-store.json。
        properties.setVectorStorePath(tempDir.resolve("unit-vector-store.json").toString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisMemoryTrimsSlidingWindowIsolatesProvidersAndChecksTurnActivity() {
        RedisAiMemoryServiceImpl memoryService = new RedisAiMemoryServiceImpl(redisUtils, properties);

        List<AiMemoryMessage> existing = new ArrayList<>();
        existing.add(new AiMemoryMessage("user", "m1", 1L));
        existing.add(new AiMemoryMessage("assistant", "a1", 2L));
        existing.add(new AiMemoryMessage("user", "m2", 3L));
        existing.add(new AiMemoryMessage("assistant", "a2", 4L));
        when(redisUtils.get("ai:memory:openai:u:7:conv_12345678")).thenReturn(existing);
        when(redisUtils.execute(any(), anyList(), any(Object[].class))).thenReturn(1L);

        memoryService.appendTurn("openai", "u:7", "conv_12345678", "generation", "m3", "a3");

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(redisUtils).execute(
                any(),
                eq(List.of("ai:memory:openai:u:7:conv_12345678", "ai:turn:openai:u:7:conv_12345678")),
                eq("generation"), eq(existing), captor.capture(), eq("missing"), eq(7200)
        );
        List<AiMemoryMessage> saved = (List<AiMemoryMessage>) captor.getValue();
        assertEquals(4, saved.size());
        assertEquals("m2", saved.get(0).getContent());
        assertEquals("a3", saved.get(3).getContent());

        when(redisUtils.get("ai:turn:openai:u:7:conv_12345678")).thenReturn("generation", (Object) null);
        assertTrue(memoryService.isTurnActive("openai", "u:7", "conv_12345678", "generation"));
        assertFalse(memoryService.isTurnActive("openai", "u:7", "conv_12345678", "generation"));

        when(redisUtils.get("ai:memory:ollama:u:7:conv_12345678")).thenReturn(null);
        assertTrue(memoryService.loadHistory("ollama", "u:7", "conv_12345678").isEmpty());

        memoryService.clear("u:7", "conv_12345678");
        verify(redisUtils).delete(List.of(
                "ai:memory:u:7:conv_12345678", "ai:turn:u:7:conv_12345678",
                "ai:memory:openai:u:7:conv_12345678", "ai:turn:openai:u:7:conv_12345678",
                "ai:memory:ollama:u:7:conv_12345678", "ai:turn:ollama:u:7:conv_12345678"
        ));

        when(redisUtils.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        assertTrue(memoryService.loadHistory("openai", "u:7", "conv_12345678").isEmpty());
    }

    @Test
    void rateLimiterBlocksRequestsAboveThreshold() {
        when(redisUtils.execute(any(), anyList(), any(Object[].class))).thenThrow(new RedisConnectionFailureException("down"));
        AiRateLimiter limiter = new AiRateLimiter(properties, redisUtils);
        assertDoesNotThrow(() -> limiter.checkAndAcquire("u:99"));
        assertDoesNotThrow(() -> limiter.checkAndAcquire("u:99"));
        BusinessException ex = assertThrows(BusinessException.class, () -> limiter.checkAndAcquire("u:99"));
        assertEquals(429, ex.getErrorCode());
    }

    @Test
    void embeddingBeansReachKnowledgeServiceOnlyWhenConfigured() {
        assertEmbeddingModels(false, false);
        properties.getOpenai().setEmbeddingModel("test-online");
        properties.getOllama().setEmbeddingModel("test-local");
        assertEmbeddingModels(false, true);
        properties.getOpenai().setApiKey("sk-test");
        assertEmbeddingModels(true, true);
        properties.getOllama().setEmbeddingModel(" ");
        assertEmbeddingModels(true, false);
    }

    private void assertEmbeddingModels(boolean online, boolean local) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(AiProperties.class, () -> properties);
            context.registerBean(ArticleMapper.class, () -> articleMapper);
            context.register(AiConfig.class, AiKnowledgeServiceImpl.class);
            context.refresh();
            var service = context.getBean(AiKnowledgeServiceImpl.class);
            var openAi = (Optional<?>) ReflectionTestUtils.getField(
                    ReflectionTestUtils.getField(service, "onlineSource"), "model");
            var ollama = (Optional<?>) ReflectionTestUtils.getField(
                    ReflectionTestUtils.getField(service, "localSource"), "model");
            assertEquals(online, openAi.isPresent());
            assertEquals(local, ollama.isPresent());
            openAi.ifPresent(model -> assertInstanceOf(OpenAiEmbeddingModel.class, model));
            ollama.ifPresent(model -> assertInstanceOf(OllamaEmbeddingModel.class, model));
        }
    }

    @Test
    void hybridRagFallsBackToKeywordRetrievalInsideTempDirOnly() {
        Article published = new Article();
        published.setId(5L);
        published.setTitle("旗舰手机续航横评");
        published.setSummary("测试了多款 6000mAh 手机续航表现");
        published.setContent("本次对比重点测试了长续航旗舰电池与快充温控表现。");
        published.setStatus(1);
        when(articleMapper.selectList(any())).thenReturn(List.of(published));

        AiKnowledgeServiceImpl service = new AiKnowledgeServiceImpl(
                articleMapper, properties, Optional.empty(), Optional.empty()
        );
        AiRagRebuildVO rebuild = service.rebuildIndex();
        assertEquals("keyword_fallback", rebuild.getRagMode());
        assertTrue(rebuild.getDocumentCount() >= 2);
        assertEquals(1, rebuild.getArticleCount());

        List<AiKnowledgeService.KnowledgeHit> guideHits = service.search("参数纠错怎么审核", 3);
        assertFalse(guideHits.isEmpty());
        assertTrue(guideHits.stream().anyMatch(h -> h.content().contains("参数纠错")));

        List<AiKnowledgeService.KnowledgeHit> articleHits = service.search("旗舰手机续航", 3);
        assertFalse(articleHits.isEmpty());
        assertTrue(articleHits.stream().anyMatch(h -> "/article/5".equals(h.url())));
    }

    @Test
    void hybridSearchPersistsReloadsIsolatesOllamaAndPreventsStaleConcurrentOverwrite(@TempDir Path temp) throws java.io.IOException {
        Article oldArt = new Article();
        oldArt.setId(101L);
        oldArt.setTitle("abcxyz");
        Article newArt = new Article();
        newArt.setId(102L);
        newArt.setTitle("同义推荐");
        when(articleMapper.selectList(any())).thenReturn(List.of(oldArt, newArt));

        Path storePath = temp.resolve("index.json");
        properties.setVectorStorePath(storePath.toString());
        properties.getOpenai().setEmbeddingModel("text-embedding-test");

        EmbeddingModel flakyThenHealthy = mock(EmbeddingModel.class);
        // 模拟管理员 A 构建时 Embedding 失败（降级为关键词模式），而管理员 B 在文章变更后构建成功（混合向量模式）
        AtomicBoolean failEmbed = new AtomicBoolean(true);
        when(flakyThenHealthy.embed(any(Document.class))).thenAnswer(invocation -> {
            if (failEmbed.get()) {
                throw new IllegalStateException("embedding timeout");
            }
            return invocation.<Document>getArgument(0).getText().contains("同义推荐")
                    ? new float[]{1, 0} : new float[]{-1, 0};
        });
        when(flakyThenHealthy.embed("abcxyz")).thenReturn(new float[]{1, 0}).thenThrow(new IllegalStateException());

        var service = new AiKnowledgeServiceImpl(articleMapper, properties, Optional.of(flakyThenHealthy), Optional.empty());

        // 1. 只读状态查询不触发 DB/Embedding
        assertFalse(service.getStatusSnapshot("openai").initialized());
        verify(articleMapper, never()).selectList(any());

        // 2. 切换至 Ollama 绝不调用在线 Embedding
        assertFalse(service.search("abcxyz", 2, "ollama").isEmpty());
        assertEquals("keyword_fallback", service.getStatusSnapshot("ollama").ragMode());
        verify(flakyThenHealthy, never()).embed(any(Document.class));

        // 3. 并发倒序发布保护（跨代次 + 降级防删盘）：
        // 管理员 A 先开始构建（gen=0, seq=1，失败降级为 keyword_fallback）
        AiKnowledgeService.PreparedIndex staleTaskA = service.prepareRebuild("openai");
        assertEquals("keyword_fallback", staleTaskA.summary().getRagMode());

        // 文章更新触发 invalidateIndex（gen=1），管理员 B 构建成功（gen=1, seq=2，hybrid）并先行发布
        service.invalidateIndex();
        failEmbed.set(false);
        AiKnowledgeService.PreparedIndex freshTaskB = service.prepareRebuild("openai");
        assertEquals("hybrid", freshTaskB.summary().getRagMode());
        assertTrue(freshTaskB.publish());
        assertTrue(Files.exists(storePath));
        assertTrue(Files.exists(temp.resolve("index.json.meta.json")));

        // 较晚完成的管理员 A 尝试发布 -> 必须被拒绝（返回 false），且不能覆盖内存为 keyword_fallback，更不能删除 B 的磁盘向量文件！
        assertFalse(staleTaskA.publish());
        assertEquals("hybrid", service.getStatusSnapshot("openai").ragMode());
        assertTrue(Files.exists(storePath), "过期降级任务绝不能删除新任务落盘的向量文件");

        // 4. 同代次并发倒序发布保护（gen=1）：seq=3 早于 seq=4，若 seq=4 先发布，seq=3 必须被拒绝
        AiKnowledgeService.PreparedIndex olderSameGen = service.prepareRebuild("openai");
        AiKnowledgeService.PreparedIndex newerSameGen = service.prepareRebuild("openai");
        assertTrue(newerSameGen.publish());
        assertFalse(olderSameGen.publish());

        // 5. 正常混合召回 + 重启加载复用磁盘向量 + 降级清理旧文件
        var urls = service.search("abcxyz", 2, "openai").stream().map(AiKnowledgeService.KnowledgeHit::url).toList();
        assertEquals(List.of("/article/101", "/article/102"), urls);
        assertEquals("/article/101", service.search("abcxyz", 1, "openai").get(0).url());

        EmbeddingModel reloadEmbedding = mock(EmbeddingModel.class);
        when(reloadEmbedding.embed("abcxyz")).thenReturn(new float[]{1, 0});
        var restarted = new AiKnowledgeServiceImpl(articleMapper, properties, Optional.of(reloadEmbedding), Optional.empty());
        assertEquals(List.of("/article/101", "/article/102"),
                restarted.search("abcxyz", 2, "openai").stream().map(AiKnowledgeService.KnowledgeHit::url).toList());
        verify(reloadEmbedding, never()).embed(any(Document.class));

        // 模型同名但地址不同，重启后必须重新生成文档向量。
        properties.getOpenai().setBaseUrl("https://another.example.test/v1");
        EmbeddingModel moved = mock(EmbeddingModel.class);
        when(moved.embed(any(Document.class))).thenReturn(new float[]{1, 0});
        when(moved.embed("abcxyz")).thenReturn(new float[]{1, 0});
        var different = new AiKnowledgeServiceImpl(articleMapper, properties, Optional.of(moved), Optional.empty());
        different.search("abcxyz", 2, "openai");
        verify(moved, atLeastOnce()).embed(any(Document.class));
        assertFalse(Files.readString(temp.resolve("index.json.meta.json")).contains("another.example.test"));

        var keywordOnly = new AiKnowledgeServiceImpl(articleMapper, properties, Optional.empty(), Optional.empty());
        assertEquals("keyword_fallback", keywordOnly.rebuildIndex("openai").getRagMode());
        assertFalse(Files.exists(storePath));
        assertFalse(Files.exists(temp.resolve("index.json.meta.json")));
    }

    @Test
    void providerServiceUsesUnifiedAtomicCasOnFirstPublishAndDoesNotPublishRagIfAuditFails() {
        properties.getOpenai().setApiKey("sk-secret-value-never-expose");
        properties.getOllama().setBaseUrl("http://127.0.0.1:1");
        User admin = new User();
        admin.setId(1L);
        when(userService.getCurrentUser()).thenReturn(admin);
        when(knowledgeService.getStatusSnapshot(anyString())).thenReturn(
                new AiKnowledgeService.KnowledgeStatus("keyword_fallback", 8, LocalDateTime.now(), true)
        );
        AiKnowledgeService.PreparedIndex preparedSuccess = mock(AiKnowledgeService.PreparedIndex.class);
        when(preparedSuccess.summary()).thenReturn(new AiRagRebuildVO("keyword_fallback", 10, 3, 25L, LocalDateTime.now()));
        AiKnowledgeService.PreparedIndex preparedFailure = mock(AiKnowledgeService.PreparedIndex.class);
        when(preparedFailure.summary()).thenReturn(new AiRagRebuildVO("keyword_fallback", 12, 4, 20L, LocalDateTime.now()));
        when(knowledgeService.prepareRebuild("ollama")).thenReturn(preparedSuccess, preparedFailure);
        doAnswer(inv -> { ((Runnable) inv.getArgument(0)).run(); return null; }).when(redisUtils).afterCommit(any());
        // 原子读取快照返回 "openai|2"，首次发布走带基线版本 2L 的 CAS 脚本
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver"))))
                .thenReturn("openai|2");
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver")),
                eq("ollama"), eq("openai"), eq(2L)))
                .thenReturn("ollama");

        AiProviderServiceImpl providerService = new AiProviderServiceImpl(
                properties, redisUtils, knowledgeService, userService, auditLogMapper, openAiChatModel, ollamaChatModel
        );

        assertEquals("openai", providerService.getActiveProvider());
        assertSame(openAiChatModel, providerService.resolveModelForProvider("openai").model());
        assertSame(ollamaChatModel, providerService.resolveModelForProvider("ollama").model());

        AiAdminConfigVO switched = providerService.switchProvider("ollama");
        assertEquals("ollama", switched.getActiveProvider());
        assertTrue(switched.isOpenaiConfigured());
        assertFalse(switched.toString().contains("sk-secret-value-never-expose"));
        verify(auditLogMapper).insertAiActionLog(1L, "SWITCH_PROVIDER", "openai -> ollama");
        verify(redisUtils).execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver")),
                eq("ollama"), eq("openai"), eq(2L));
        verify(knowledgeService, never()).rebuildIndex();

        when(redisUtils.get(properties.getProviderRedisKey())).thenReturn("ollama");
        assertSame(ollamaChatModel, providerService.resolveActiveModel().model());
        assertFalse(providerService.getPublicStatus().isProviderReady());

        // 审计成功 -> publish() 返回 true 生效；过期被拒绝 -> 返回 SUPERSEDED 并补充审计；审计失败 -> publish() 不执行
        when(preparedSuccess.publish()).thenReturn(true);
        AiRagRebuildVO rebuilt = providerService.rebuildKnowledge();
        assertEquals(10, rebuilt.getDocumentCount());
        assertTrue(rebuilt.isPublished());
        assertEquals("PUBLISHED", rebuilt.getStatus());
        verify(auditLogMapper).insertAiActionLog(eq(1L), eq("REBUILD_RAG"), contains("provider=ollama"));
        verify(preparedSuccess, times(1)).publish();

        AiKnowledgeService.PreparedIndex preparedSuperseded = mock(AiKnowledgeService.PreparedIndex.class);
        when(preparedSuperseded.summary()).thenReturn(new AiRagRebuildVO("keyword_fallback", 9, 2, 15L, LocalDateTime.now()));
        when(preparedSuperseded.publish()).thenReturn(false);
        when(knowledgeService.prepareRebuild("ollama")).thenReturn(preparedSuperseded, preparedFailure);
        AiRagRebuildVO supersededResult = providerService.rebuildKnowledge();
        assertFalse(supersededResult.isPublished());
        assertEquals("SUPERSEDED", supersededResult.getStatus());
        verify(auditLogMapper).insertAiActionLog(eq(1L), eq("REBUILD_RAG_SUPERSEDED"), contains("docs=9"));

        doThrow(new IllegalStateException("audit insert error"))
                .when(auditLogMapper).insertAiActionLog(eq(1L), eq("REBUILD_RAG"), contains("docs=12"));
        assertThrows(IllegalStateException.class, providerService::rebuildKnowledge);
        verify(preparedFailure, never()).publish();

        assertThrows(BusinessException.class, () -> providerService.switchProvider("anthropic"));
    }

    @Test
    void switchProviderReportsConflictAndPendingSyncAccurately() {
        User admin = new User();
        admin.setId(1L);
        when(userService.getCurrentUser()).thenReturn(admin);
        when(knowledgeService.getStatusSnapshot(anyString())).thenReturn(
                new AiKnowledgeService.KnowledgeStatus("keyword_fallback", 5, LocalDateTime.now(), true)
        );
        doAnswer(inv -> { ((Runnable) inv.getArgument(0)).run(); return null; }).when(redisUtils).afterCommit(any());
        var service = new AiProviderServiceImpl(
                properties, redisUtils, knowledgeService, userService, auditLogMapper, openAiChatModel, ollamaChatModel
        );

        // 1. 并发 CAS 冲突：请求切 ollama，但 Redis 已被另一管理员推进并返回权威值 openai -> 返回 CONFLICT 且 activeProvider=openai
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver"))))
                .thenReturn("openai|3");
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver")),
                eq("ollama"), eq("openai"), eq(3L)))
                .thenReturn("openai");
        AiAdminConfigVO conflictVo = service.switchProvider("ollama");
        assertEquals("CONFLICT", conflictVo.getSyncStatus());
        assertEquals("openai", conflictVo.getActiveProvider());
        verify(auditLogMapper).insertAiActionLog(eq(1L), eq("SWITCH_PROVIDER_CONFLICT"), contains("active=openai"));

        // 2. Redis 暂时不可用：本节点生效，返回 PENDING_SYNC
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver"))))
                .thenReturn("openai|4");
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver")),
                eq("ollama"), eq("openai"), eq(4L)))
                .thenThrow(new RedisConnectionFailureException("down"));
        AiAdminConfigVO pendingVo = service.switchProvider("ollama");
        assertEquals("PENDING_SYNC", pendingVo.getSyncStatus());
        assertEquals("ollama", pendingVo.getActiveProvider());
    }

    @Test
    void knowledgeFirstInitRetriesWithoutNullPointerWhenInvalidatedMidBuild() {
        Article updated = new Article();
        updated.setId(77L);
        updated.setTitle("并发更新后的旗舰评测");
        updated.setContent("本次实测续航表现非常出色");
        updated.setStatus(1);

        var service = new AiKnowledgeServiceImpl(articleMapper, properties, Optional.empty(), Optional.empty());
        AtomicBoolean firstCall = new AtomicBoolean(true);
        when(articleMapper.selectList(any())).thenAnswer(inv -> {
            // 模拟首次冷启动构建中途管理员修改文章触发 invalidateIndex()
            if (firstCall.compareAndSet(true, false)) {
                service.invalidateIndex();
            }
            return List.of(updated);
        });

        List<AiKnowledgeService.KnowledgeHit> hits = service.search("旗舰评测", 3, "openai");
        assertFalse(hits.isEmpty(), "首次初始化期间发生失效后应自动重试，不得抛出空指针或丢失结果");
        assertTrue(hits.stream().anyMatch(h -> "/article/77".equals(h.url())));
    }

    @Test
    void ollamaStreamingChatModelEnforcesWebClientReadTimeoutAgainstSlowServer() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        CountDownLatch releaseServer = new CountDownLatch(1);
        HttpServer slowServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        slowServer.createContext("/api/chat", exchange -> {
            requestReceived.countDown();
            try {
                releaseServer.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        ExecutorService serverExec = Executors.newSingleThreadExecutor();
        slowServer.setExecutor(serverExec);
        slowServer.start();
        try {
            String baseUrl = "http://127.0.0.1:" + slowServer.getAddress().getPort();
            var model = AiConfig.createOllamaChatModel(baseUrl, "demo", Duration.ofSeconds(1), Duration.ofMillis(350));
            long start = System.currentTimeMillis();
            assertThrows(Exception.class, () -> model.stream(new Prompt("hello")).blockLast(Duration.ofSeconds(4)));
            long elapsed = System.currentTimeMillis() - start;
            assertTrue(requestReceived.await(1, TimeUnit.SECONDS));
            assertTrue(elapsed < 3_000L, "Ollama 流式 WebClient 读取超时应在底层快速触发，实际耗时 " + elapsed + "ms");
        } finally {
            releaseServer.countDown();
            slowServer.stop(0);
            serverExec.shutdownNow();
        }
    }

    @Test
    void ollamaStatusChecksInstalledModelUsingOneProviderReadPerRequest() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/tags", exchange -> {
            byte[] body = "{\"models\":[{\"name\":\"demo:latest\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            properties.getOllama().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            properties.getOllama().setModel("demo");
            when(redisUtils.get(anyString())).thenReturn("ollama", "openai", "ollama");
            when(knowledgeService.getStatusSnapshot(anyString())).thenReturn(
                    new AiKnowledgeService.KnowledgeStatus("keyword_fallback", 0, null, false)
            );
            var service = new AiProviderServiceImpl(properties, redisUtils, knowledgeService,
                    userService, auditLogMapper, openAiChatModel, ollamaChatModel);
            var status = service.getPublicStatus();
            assertEquals("ollama", status.getActiveProvider());
            assertEquals("demo", status.getModelName());
            assertTrue(status.isProviderReady());
            assertSame(openAiChatModel, service.resolveActiveModel().model());
            properties.getOllama().setModel("missing");
            assertFalse(service.getPublicStatus().isProviderReady());
            verify(redisUtils, times(3)).get(anyString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void providerPublishesWithCasOnFirstCommitAndRetriesWithSameBaseVersion() {
        User admin = new User();
        admin.setId(1L);
        when(userService.getCurrentUser()).thenReturn(admin);
        when(knowledgeService.getStatusSnapshot(anyString())).thenReturn(
                new AiKnowledgeService.KnowledgeStatus("keyword_fallback", 0, null, false)
        );
        var service = new AiProviderServiceImpl(properties, redisUtils, knowledgeService,
                userService, auditLogMapper, openAiChatModel, ollamaChatModel);
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver"))))
                .thenReturn("openai|5");

        service.switchProvider("ollama");
        var commit = ArgumentCaptor.forClass(Runnable.class);
        verify(redisUtils).afterCommit(commit.capture());

        // 首次提交遇到 Redis 中断 -> 记 pendingWrite；恢复后重试走同一 CAS 脚本，若另一实例已改为 openai 则采纳权威值
        when(redisUtils.execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver")),
                eq("ollama"), eq("openai"), eq(5L)))
                .thenThrow(new RedisConnectionFailureException("down"))
                .thenReturn("openai");
        commit.getValue().run();
        AiAdminConfigVO recovered = service.getAdminConfig();
        assertEquals("openai", recovered.getActiveProvider());
        assertEquals("SYNCED", recovered.getSyncStatus());
        verify(redisUtils, times(2)).execute(any(), eq(List.of("ai:config:provider", "ai:config:provider:ver")),
                eq("ollama"), eq("openai"), eq(5L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void siteToolsVerifyPriceSortBrandStrippedMatchBrandTreeRelatedChipsHotSourceAndStrictProposals() {
        for (Method m : AiSiteTools.class.getDeclaredMethods()) {
            String name = m.getName().toLowerCase();
            assertFalse(name.contains("delete") || name.contains("password") || name.contains("role")
                    || name.contains("review") || name.contains("switchprovider") || name.contains("flush"),
                    "前台 AI 工具不应包含敏感方法: " + m.getName());
        }

        AiToolContext guestCtx = new AiToolContext(null, "openai");
        AiSiteTools tools = new AiSiteTools(
                guestCtx, deviceService, deviceMapper, brandService, knowledgeService, favoriteMapper, correctionMapper
        );

        DeviceBriefVO cheapPhone = new DeviceBriefVO();
        cheapPhone.setId(1L);
        cheapPhone.setSlug("redmi-14c");
        cheapPhone.setName("Redmi 14C");
        cheapPhone.setBrand("Redmi");
        cheapPhone.setCategory("phones");
        cheapPhone.setPrice("¥499 起");
        cheapPhone.setPriceValue(BigDecimal.valueOf(499));
        when(deviceService.searchDevicesForAi(any())).thenReturn(PageVO.of(List.of(cheapPhone), 1, 1, 5));

        tools.searchDevices("phones", null, "骁龙", null, 4000, "price_value", 5);
        ArgumentCaptor<DevicePageQueryDTO> queryCaptor = ArgumentCaptor.forClass(DevicePageQueryDTO.class);
        verify(deviceService).searchDevicesForAi(queryCaptor.capture());
        assertEquals("priceValue", queryCaptor.getValue().getOrderBy());
        assertEquals(Boolean.TRUE, queryCaptor.getValue().getIsAsc());
        assertEquals("骁龙", queryCaptor.getValue().getKeyword());

        Device iphone16e = makeDevice(20L, "apple-iphone-16e", "Apple iPhone 16e", "Apple", "phones", "¥4499 起");
        Device iphone16 = makeDevice(19L, "apple-iphone-16", "Apple iPhone 16", "Apple", "phones", "¥5999 起");
        Device iphone16Pro = makeDevice(21L, "apple-iphone-16-pro", "Apple iPhone 16 Pro", "Apple", "phones", "¥7999 起");
        when(deviceMapper.selectOne(any())).thenReturn(null);
        when(deviceMapper.selectList(any())).thenReturn(List.of(iphone16e, iphone16, iphone16Pro));

        DeviceDetailVO detailVO = new DeviceDetailVO();
        detailVO.setId(19L);
        detailVO.setSlug("apple-iphone-16");
        detailVO.setName("Apple iPhone 16");
        detailVO.setBrand("Apple");
        detailVO.setCategory("phones");
        detailVO.setPrice("¥5999 起");
        DeviceBriefVO chip = new DeviceBriefVO();
        chip.setId(99L);
        chip.setSlug("apple-a18");
        chip.setName("Apple A18");
        chip.setBrand("Apple");
        chip.setCategory("mobile-socs");
        detailVO.setRelatedChips(List.of(chip));
        when(deviceService.getAdminDetailById(19L)).thenReturn(detailVO);

        Map<String, Object> detailResult = tools.getDeviceDetail("iPhone 16");
        assertEquals(true, detailResult.get("found"));
        assertEquals("Apple iPhone 16", detailResult.get("name"));
        List<Map<String, Object>> chips = (List<Map<String, Object>>) detailResult.get("relatedChips");
        assertNotNull(chips);
        assertEquals("Apple A18", chips.get(0).get("name"));

        DeviceDetailVO proDetailVO = new DeviceDetailVO();
        proDetailVO.setId(21L);
        proDetailVO.setSlug("apple-iphone-16-pro");
        proDetailVO.setName("Apple iPhone 16 Pro");
        proDetailVO.setBrand("Apple");
        proDetailVO.setCategory("phones");
        when(deviceService.getAdminDetailById(21L)).thenReturn(proDetailVO);
        assertEquals("Apple iPhone 16 Pro", tools.getDeviceDetail("iPhone16Pro").get("name"));

        Map<String, Object> ambiguousDetail = tools.getDeviceDetail("iPhone");
        assertEquals(false, ambiguousDetail.get("found"));
        assertEquals(true, ambiguousDetail.get("ambiguous"));
        assertEquals(3, ((List<?>) ambiguousDetail.get("candidates")).size());

        BrandTreeVO redMagic = new BrandTreeVO(3L, "红魔", "努比亚", "中兴", 3, "SUB_BRAND", "游戏手机子品牌", null, null, null, 1, 31L, List.of());
        BrandTreeVO nubia = new BrandTreeVO(2L, "努比亚", "中兴", "中兴", 2, "SUB_BRAND", "子品牌", null, null, null, 1, 50L, List.of(redMagic));
        BrandTreeVO zte = new BrandTreeVO(1L, "中兴", null, "中兴", 1, "ROOT", "母品牌", null, null, null, 1, 80L, List.of(nubia));
        when(brandService.getBrandTree(null)).thenReturn(List.of(zte));

        Map<String, Object> redMagicInfo = tools.getBrandInfo("红魔");
        assertEquals(true, redMagicInfo.get("found"));
        assertEquals("努比亚", redMagicInfo.get("parentBrand"));
        assertEquals("中兴", redMagicInfo.get("rootBrand"));

        Map<String, Object> zteInfo = tools.getBrandInfo("中兴");
        assertEquals(List.of("努比亚", "红魔"), zteInfo.get("allDescendantBrands"));

        when(deviceService.getHotDevicesWithSource("phones", 2)).thenReturn(List.of(
                new DeviceService.HotDeviceItem(cheapPhone, 15L, true),
                new DeviceService.HotDeviceItem(chip, 0L, false)
        ));
        Map<String, Object> hotResult = tools.getHotDevices("phones", 2);
        assertEquals(1, hotResult.get("realHeatCount"));
        assertEquals(1, hotResult.get("fallbackCount"));
        List<Map<String, Object>> hotItems = (List<Map<String, Object>>) hotResult.get("items");
        assertEquals("real_heat", hotItems.get(0).get("source"));
        assertEquals("recent_release_fallback", hotItems.get(1).get("source"));

        assertEquals(false, tools.getMyFavorites().get("authenticated"));
        assertEquals(false, tools.getMyCorrections().get("authenticated"));
        verify(favoriteMapper, never()).selectList(any());
        verify(correctionMapper, never()).selectTickets(any(), any(), any(), anyBoolean());

        assertEquals(false, tools.proposeUserAction("DELETE_DEVICE", "apple-iphone-16", "test").get("accepted"));

        when(deviceMapper.selectOne(any())).thenReturn(iphone16, null, null);
        when(deviceMapper.selectList(any())).thenReturn(List.of());
        Map<String, Object> missingTarget = tools.proposeUserAction("ADD_TO_COMPARE", "apple-iphone-16,不存在的机型", "对比");
        assertEquals(false, missingTarget.get("accepted"));
        assertEquals(List.of("不存在的机型"), missingTarget.get("unresolved"));
        assertTrue(guestCtx.getPendingActions().isEmpty());

        Device d1 = makeDevice(1L, "d1", "Phone 1", "B", "phones", "¥1000");
        Device d2 = makeDevice(2L, "d2", "Phone 2", "B", "phones", "¥2000");
        Device d3 = makeDevice(3L, "d3", "Phone 3", "B", "phones", "¥3000");
        Device d4 = makeDevice(4L, "d4", "Phone 4", "B", "phones", "¥4000");
        Device d5 = makeDevice(5L, "d5", "Phone 5", "B", "phones", "¥5000");
        when(deviceMapper.selectOne(any())).thenReturn(d1, d2, d3, d4, d5);
        assertEquals(false, tools.proposeUserAction("ADD_TO_COMPARE", "d1,d2,d3,d4,d5", "对比").get("accepted"));
        assertTrue(guestCtx.getPendingActions().isEmpty());

        when(deviceMapper.selectOne(any())).thenReturn(iphone16);
        assertEquals(true, tools.proposeUserAction("FAVORITE_DEVICE", "apple-iphone-16", "符合预算").get("accepted"));
        assertEquals(1, guestCtx.getPendingActions().size());
        verify(favoriteMapper, never()).insert(any(UserFavorite.class));

        Map<String, Object> duplicate = tools.proposeUserAction("FAVORITE_DEVICE", "apple-iphone-16", "再次收藏");
        assertEquals(false, duplicate.get("accepted"));
        assertEquals("duplicate", duplicate.get("reason"));
        assertFalse(String.valueOf(duplicate.get("note")).contains("请提示用户在卡片上点击确认"));

        Device laptop = makeDevice(50L, "macbook-pro", "MacBook Pro", "Apple", "laptops", "¥14999");
        when(deviceMapper.selectOne(any())).thenReturn(iphone16, laptop);
        assertEquals(false, tools.proposeUserAction("ADD_TO_COMPARE", "apple-iphone-16,macbook-pro", "对比").get("accepted"));
    }

    @Test
    void chatServicePinsProviderAbortsClearedTurnAndCancelsBothInitialAndToolRag() throws Exception {
        AiProviderService providerService = mock(AiProviderService.class);
        AiMemoryService memoryService = mock(AiMemoryService.class);
        AiRateLimiter rateLimiter = mock(AiRateLimiter.class);

        // 1. 线程池拒绝返回 503
        Executor rejectingExecutor = command -> {
            throw new TaskRejectedException("queue full");
        };
        when(providerService.getActiveProvider()).thenReturn("openai");
        when(memoryService.beginTurn("openai", "g:vis_12345678", "conv_12345678")).thenReturn("gen-1");
        AiChatServiceImpl rejectingService = new AiChatServiceImpl(
                providerService, memoryService, knowledgeService, rateLimiter,
                deviceService, deviceMapper, brandService, favoriteMapper,
                correctionMapper, userMapper, rejectingExecutor
        );
        AiChatRequestDTO req = new AiChatRequestDTO();
        req.setConversationId("conv_12345678");
        req.setVisitorId("vis_12345678");
        req.setMessage("推荐一台手机");
        assertEquals(503, assertThrows(BusinessException.class, () -> rejectingService.streamChat(req, "127.0.0.1")).getErrorCode());

        // 2. 排队期间切换引擎 -> 仍固定按 ollama 执行，且 Tool Calling searchSiteKnowledge 同样走受限执行器
        AtomicReference<Runnable> queuedTask = new AtomicReference<>();
        AiChatServiceImpl queuedService = new AiChatServiceImpl(
                providerService, memoryService, knowledgeService, rateLimiter,
                deviceService, deviceMapper, brandService, favoriteMapper,
                correctionMapper, userMapper, queuedTask::set, Runnable::run
        );
        when(providerService.getActiveProvider()).thenReturn("ollama");
        when(memoryService.beginTurn("ollama", "g:vis_12345678", "conv_12345678")).thenReturn("gen-ollama");
        when(memoryService.isTurnActive("ollama", "g:vis_12345678", "conv_12345678", "gen-ollama")).thenReturn(true);
        when(providerService.resolveModelForProvider("ollama")).thenReturn(
                new AiProviderService.ActiveModel("ollama", "qwen2.5:7b", ollamaChatModel, true)
        );
        when(ollamaChatModel.getOptions()).thenReturn(ToolCallingChatOptions.builder().build());
        when(ollamaChatModel.stream(any(Prompt.class))).thenReturn(Flux.just(
                new ChatResponse(List.of(new Generation(new AssistantMessage("本地回答"))))
        ));
        when(knowledgeService.search(anyString(), eq(3), eq("ollama"))).thenReturn(List.of());
        when(memoryService.loadHistory("ollama", "g:vis_12345678", "conv_12345678")).thenReturn(List.of());

        queuedService.streamChat(req, "127.0.0.1");
        lenient().when(providerService.getActiveProvider()).thenReturn("openai");
        queuedTask.get().run();

        verify(providerService).resolveModelForProvider("ollama");
        verify(ollamaChatModel).stream(any(Prompt.class));
        verify(openAiChatModel, never()).stream(any(Prompt.class));
        verify(memoryService).appendTurn("ollama", "g:vis_12345678", "conv_12345678", "gen-ollama", "推荐一台手机", "本地回答");

        // 3. 排队期间清空对话 -> 立即终止
        AtomicReference<Runnable> clearedTask = new AtomicReference<>();
        AiChatServiceImpl clearedService = new AiChatServiceImpl(
                providerService, memoryService, knowledgeService, rateLimiter,
                deviceService, deviceMapper, brandService, favoriteMapper,
                correctionMapper, userMapper, clearedTask::set, Runnable::run
        );
        when(providerService.getActiveProvider()).thenReturn("openai");
        when(memoryService.beginTurn("openai", "g:vis_12345678", "conv_12345678")).thenReturn("gen-stale");
        when(memoryService.isTurnActive("openai", "g:vis_12345678", "conv_12345678", "gen-stale")).thenReturn(false);

        clearedService.streamChat(req, "127.0.0.1");
        clearedTask.get().run();
        verify(providerService, never()).resolveModelForProvider("openai");

        // 4. Tool Calling 阶段的 searchSiteKnowledge 同样共享 aiRagExecutor 与 FutureTask.cancel(true) 中断取消
        ExecutorService streamPool = Executors.newSingleThreadExecutor();
        ExecutorService ragPool = Executors.newSingleThreadExecutor();
        try {
            CountDownLatch toolRagEntered = new CountDownLatch(1);
            CountDownLatch toolRagInterrupted = new CountDownLatch(1);
            CountDownLatch streamDone = new CountDownLatch(1);
            AtomicReference<String> toolRagThreadName = new AtomicReference<>();
            when(providerService.getActiveProvider()).thenReturn("ollama");
            when(memoryService.beginTurn("ollama", "g:vis_12345678", "conv_12345678")).thenReturn("gen-tool-cancel");
            when(memoryService.isTurnActive("ollama", "g:vis_12345678", "conv_12345678", "gen-tool-cancel")).thenReturn(true);
            when(knowledgeService.search(anyString(), eq(3), eq("ollama"))).thenReturn(List.of());
            when(knowledgeService.search(anyString(), eq(4), eq("ollama"))).thenAnswer(inv -> {
                toolRagThreadName.set(Thread.currentThread().getName());
                toolRagEntered.countDown();
                try {
                    Thread.sleep(10_000L);
                } catch (InterruptedException ex) {
                    toolRagInterrupted.countDown();
                    Thread.currentThread().interrupt();
                }
                return List.of();
            });
            when(ollamaChatModel.stream(any(Prompt.class))).thenAnswer(inv -> {
                Prompt p = inv.getArgument(0);
                if (p.getOptions() instanceof ToolCallingChatOptions opts) {
                    for (ToolCallback cb : opts.getToolCallbacks()) {
                        if ("searchSiteKnowledge".equals(cb.getToolDefinition().name())) {
                            cb.call("{\"query\":\"参数纠错规则\"}");
                        }
                    }
                }
                return Flux.empty();
            });
            AiChatServiceImpl toolCancelService = new AiChatServiceImpl(
                    providerService, memoryService, knowledgeService, rateLimiter,
                    deviceService, deviceMapper, brandService, favoriteMapper,
                    correctionMapper, userMapper,
                    cmd -> streamPool.execute(() -> {
                        try {
                            cmd.run();
                        } finally {
                            streamDone.countDown();
                        }
                    }),
                    cmd -> ragPool.execute(() -> {
                        Thread.currentThread().setName("test-ai-rag-worker");
                        cmd.run();
                    })
            );
            SseEmitter emitter = toolCancelService.streamChat(req, "127.0.0.1");
            assertTrue(toolRagEntered.await(2, TimeUnit.SECONDS));
            assertEquals("test-ai-rag-worker", toolRagThreadName.get(), "Tool Calling 检索必须走受限 aiRagExecutor");
            Runnable timeoutCallback = (Runnable) ReflectionTestUtils.getField(emitter, "timeoutCallback");
            assertNotNull(timeoutCallback);
            timeoutCallback.run();
            assertTrue(toolRagInterrupted.await(2, TimeUnit.SECONDS), "连接取消应中断阻塞中的 Tool Calling RAG 任务");
            assertTrue(streamDone.await(2, TimeUnit.SECONDS), "SSE 工作线程应及时释放");
        } finally {
            streamPool.shutdownNow();
            ragPool.shutdownNow();
        }
    }

    @Test
    void secretCipherEncryptsDecryptsAndMasksKeysCleanly() {
        AiSecretCipher cipher = new AiSecretCipher("unit-test-secret-key");
        String plain = "sk-deepseek-secret-9988";
        String enc1 = cipher.encrypt(plain);
        String enc2 = cipher.encrypt(plain);
        assertTrue(enc1.startsWith("enc:v1:"));
        assertNotEquals(enc1, enc2, "每次加密应使用独立随机 IV");
        assertFalse(enc1.contains(plain));
        assertEquals(plain, cipher.decrypt(enc1));
        assertEquals("", cipher.decrypt("enc:v1:corrupted-base64!!!"));
        assertEquals("", cipher.decrypt(""));
        assertEquals("sk-****9988", cipher.mask(plain));
        assertEquals("****", cipher.mask("short"));
        assertEquals("", cipher.mask("   "));
    }

    @Test
    void updateConfigPersistsEncryptedKeyHotReloadsModelsAndTestsConnectivity() throws Exception {
        HttpServer mockApi = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> observedAuth = new AtomicReference<>();
        mockApi.createContext("/v1/models", exchange -> {
            observedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"data\":[{\"id\":\"deepseek-reasoner\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockApi.createContext("/api/tags", exchange -> {
            byte[] body = "{\"models\":[{\"name\":\"qwen2.5:14b\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockApi.start();
        try {
            String baseUrl = "http://127.0.0.1:" + mockApi.getAddress().getPort();
            AiProperties props = new AiProperties();
            AiRuntimeConfigMapper runtimeMapper = mock(AiRuntimeConfigMapper.class);
            AiSecretCipher cipher = new AiSecretCipher("unit-test-secret-key");
            AtomicReference<AiRuntimeConfig> dbRow = new AtomicReference<>();
            when(runtimeMapper.selectSingletonForUpdate()).thenAnswer(inv -> dbRow.get());
            when(runtimeMapper.insert(any(AiRuntimeConfig.class))).thenAnswer(inv -> {
                dbRow.set(inv.getArgument(0));
                return 1;
            });
            when(runtimeMapper.updateById(any(AiRuntimeConfig.class))).thenAnswer(inv -> {
                dbRow.set(inv.getArgument(0));
                return 1;
            });

            User admin = new User();
            admin.setId(1L);
            when(userService.getCurrentUser()).thenReturn(admin);
            when(knowledgeService.getStatusSnapshot(anyString())).thenReturn(
                    new AiKnowledgeService.KnowledgeStatus("hybrid", 5, LocalDateTime.now(), true));
            doAnswer(inv -> {
                inv.<Runnable>getArgument(0).run();
                return null;
            }).when(redisUtils).afterCommit(any(Runnable.class));

            AiProviderServiceImpl service = new AiProviderServiceImpl(
                    props, redisUtils, knowledgeService, userService, auditLogMapper,
                    openAiChatModel, ollamaChatModel,
                    new AiConfigTransactionService(runtimeMapper, auditLogMapper, redisUtils), runtimeMapper, cipher);

            AiConfigUpdateDTO dto = new AiConfigUpdateDTO();
            dto.setConfigVersion(0L);
            dto.setOpenaiBaseUrl(baseUrl + "/");
            dto.setOpenaiApiKey("sk-live-secret-123456");
            dto.setOpenaiModel("deepseek-reasoner");
            dto.setOpenaiEmbeddingModel("text-embedding-3-small");
            dto.setOllamaBaseUrl(baseUrl);
            dto.setOllamaModel("qwen2.5:14b");
            dto.setOllamaEmbeddingModel("nomic-embed-text");
            dto.setRateLimitPerMinute(45);
            dto.setMemoryMaxMessages(16);
            dto.setMemoryTtlMinutes(180L);

            AiAdminConfigVO saved = service.updateConfig(dto);
            assertTrue(saved.isOpenaiConfigured());
            assertEquals("sk-****3456", saved.getOpenaiApiKeyMasked());
            assertEquals(baseUrl, saved.getOpenaiBaseUrl());
            assertEquals("deepseek-reasoner", saved.getOpenaiModel());
            assertEquals(45, saved.getRateLimitPerMinute());
            assertEquals(16, saved.getMemoryMaxMessages());
            assertEquals(180L, saved.getMemoryTtlMinutes());
            assertNotNull(dbRow.get());
            assertTrue(dbRow.get().getOpenaiApiKeyEnc().startsWith("enc:v1:"));
            assertFalse(dbRow.get().getOpenaiApiKeyEnc().contains("sk-live-secret-123456"));

            ArgumentCaptor<String> auditCaptor = ArgumentCaptor.forClass(String.class);
            verify(auditLogMapper).insertAiActionLog(eq(1L), eq("UPDATE_CONFIG"), auditCaptor.capture());
            assertFalse(auditCaptor.getValue().contains("sk-live-secret-123456"), "审计日志严禁包含 API Key 明文");
            assertTrue(auditCaptor.getValue().contains("apiKey=updated"));
            verify(knowledgeService, atLeastOnce()).refreshEmbeddingModels(any(), any());

            // 连通性检测应使用热更新后的最新密钥与地址
            AiConnectionTestVO openAiTest = service.testConnection("openai");
            assertTrue(openAiTest.isReachable());
            assertTrue(openAiTest.isModelReady());
            assertEquals("Bearer sk-live-secret-123456", observedAuth.get());
            AiConnectionTestVO ollamaTest = service.testConnection("ollama");
            assertTrue(ollamaTest.isReachable());
            assertTrue(ollamaTest.isModelReady());

            // 留空密钥保存应保留原密钥
            AiConfigUpdateDTO keepKeyDto = new AiConfigUpdateDTO();
            keepKeyDto.setConfigVersion(saved.getConfigVersion());
            keepKeyDto.setOpenaiBaseUrl(baseUrl);
            keepKeyDto.setOpenaiApiKey("");
            keepKeyDto.setClearOpenaiApiKey(false);
            keepKeyDto.setOpenaiModel("deepseek-reasoner");
            keepKeyDto.setOpenaiEmbeddingModel("");
            keepKeyDto.setOllamaBaseUrl(baseUrl);
            keepKeyDto.setOllamaModel("qwen2.5:14b");
            keepKeyDto.setOllamaEmbeddingModel("");
            keepKeyDto.setRateLimitPerMinute(30);
            keepKeyDto.setMemoryMaxMessages(12);
            keepKeyDto.setMemoryTtlMinutes(90L);
            AiAdminConfigVO kept = service.updateConfig(keepKeyDto);
            keepKeyDto.setConfigVersion(kept.getConfigVersion());
            assertTrue(kept.isOpenaiConfigured());
            assertEquals("sk-****3456", kept.getOpenaiApiKeyMasked());
            assertEquals(30, kept.getRateLimitPerMinute());

            // 路径、端口和协议都是密钥的使用边界，拒绝时不能更新配置或写审计。
            AiModelListRequestDTO models = new AiModelListRequestDTO();
            models.setProvider("openai");
            observedAuth.set(null);
            for (String other : List.of(baseUrl + "/tenant", baseUrl.replace("http:", "https:"),
                    "http://127.0.0.1:1", baseUrl + "?v=2", baseUrl + "#other")) {
                keepKeyDto.setOpenaiBaseUrl(other);
                models.setBaseUrl(other);
                assertEquals(400, assertThrows(BusinessException.class, () -> service.updateConfig(keepKeyDto)).getErrorCode());
                assertEquals(400, assertThrows(BusinessException.class, () -> service.listAvailableModels(models)).getErrorCode());
            }
            assertNull(observedAuth.get());
            assertEquals(baseUrl, dbRow.get().getOpenaiBaseUrl());
            verify(runtimeMapper, times(1)).updateById(any(AiRuntimeConfig.class));
            verify(auditLogMapper, times(2)).insertAiActionLog(eq(1L), eq("UPDATE_CONFIG"), anyString());
            models.setBaseUrl(baseUrl + "/");
            service.listAvailableModels(models);
            assertEquals("Bearer sk-live-secret-123456", observedAuth.get());

            // 换地址可显式清空，后续连通性探测不会再带上旧密钥。
            keepKeyDto.setOpenaiBaseUrl(baseUrl + "/tenant");
            keepKeyDto.setClearOpenaiApiKey(true);
            AiAdminConfigVO cleared = service.updateConfig(keepKeyDto);
            assertEquals("", dbRow.get().getOpenaiApiKeyEnc());
            assertFalse(cleared.isOpenaiConfigured());
            assertEquals("", cleared.getOpenaiApiKeyMasked());
            AiConnectionTestVO noKeyTest = service.testConnection("openai");
            assertFalse(noKeyTest.isReachable());

            // 非法协议与互斥参数必须拒绝
            keepKeyDto.setOpenaiApiKey("sk-conflict-key");
            assertThrows(BusinessException.class, () -> service.updateConfig(keepKeyDto));
            keepKeyDto.setClearOpenaiApiKey(false);
            keepKeyDto.setOpenaiApiKey("");
            keepKeyDto.setOpenaiBaseUrl("ftp://invalid.local");
            assertThrows(BusinessException.class, () -> service.updateConfig(keepKeyDto));
            keepKeyDto.setOpenaiBaseUrl("http://user:pass@invalid.local");
            assertThrows(BusinessException.class, () -> service.updateConfig(keepKeyDto));
        } finally {
            mockApi.stop(0);
        }
    }

    @Test
    void runtimeConfigIgnoresDelayedCommitAndReadsNewerDatabaseVersions() {
        AiRuntimeConfigMapper mapper = mock(AiRuntimeConfigMapper.class);
        AtomicReference<AiRuntimeConfig> row = new AtomicReference<>();
        when(mapper.selectSingletonForUpdate()).thenAnswer(inv -> row.get());
        when(mapper.insert(any(AiRuntimeConfig.class))).thenAnswer(inv -> {
            row.set(inv.getArgument(0));
            return 1;
        });
        when(mapper.updateById(any(AiRuntimeConfig.class))).thenReturn(1);
        User admin = new User();
        admin.setId(1L);
        when(userService.getCurrentUser()).thenReturn(admin);
        when(knowledgeService.getStatusSnapshot(anyString())).thenReturn(
                new AiKnowledgeService.KnowledgeStatus("keyword_fallback", 0, null, false));
        var service = new AiProviderServiceImpl(properties, redisUtils, knowledgeService, userService,
                auditLogMapper, openAiChatModel, ollamaChatModel,
                new AiConfigTransactionService(mapper, auditLogMapper, redisUtils), mapper, new AiSecretCipher("test"));
        var dto = new AiConfigUpdateDTO();
        dto.setOpenaiBaseUrl("https://api.example.test");
        dto.setOpenaiModel("cloud");
        dto.setOllamaBaseUrl("http://localhost:11434");
        dto.setOllamaModel("local");
        dto.setMemoryMaxMessages(12);
        dto.setMemoryTtlMinutes(120L);
        dto.setConfigVersion(0L);
        dto.setRateLimitPerMinute(31);
        service.updateConfig(dto);
        dto.setConfigVersion(1L);
        dto.setRateLimitPerMinute(42);
        service.updateConfig(dto);
        var commits = ArgumentCaptor.forClass(Runnable.class);
        verify(redisUtils, times(2)).afterCommit(commits.capture());
        commits.getAllValues().get(1).run();
        commits.getAllValues().get(0).run();
        assertEquals(42, properties.getRateLimitPerMinute());
        assertEquals(2L, row.get().getVersion());

        // 模拟另一节点提交，先由对话请求拉取，再验证管理页不受对话轮询间隔影响。
        row.get().setVersion(3L);
        row.get().setOpenaiModel("other-cloud");
        when(mapper.selectNewerThan(2L)).thenReturn(row.get());
        service.resolveModelForProvider("openai");
        assertEquals("other-cloud", properties.getOpenai().getModel());
        row.get().setVersion(4L);
        row.get().setRateLimitPerMinute(53);
        when(mapper.selectNewerThan(3L)).thenReturn(row.get());
        assertEquals(53, service.getAdminConfig().getRateLimitPerMinute());
    }

    @Test
    void environmentKeyIsBoundToOriginalEndpointAcrossStartupAndFirstSave() {
        AiProperties props = new AiProperties();
        props.getOpenai().setBaseUrl("https://api.example.com/gateway");
        props.getOpenai().setApiKey("unit-environment-key");
        AiRuntimeConfigMapper mapper = mock(AiRuntimeConfigMapper.class);
        AiProviderServiceImpl service = new AiProviderServiceImpl(props, redisUtils, knowledgeService,
                userService, auditLogMapper, openAiChatModel, ollamaChatModel,
                new AiConfigTransactionService(mapper, auditLogMapper, redisUtils), mapper, new AiSecretCipher("unit-test"));
        User admin = new User();
        admin.setId(1L);
        when(userService.getCurrentUser()).thenReturn(admin);
        AiConfigUpdateDTO dto = new AiConfigUpdateDTO();
        dto.setConfigVersion(0L);
        dto.setOpenaiBaseUrl("https://other.example.com/gateway");
        dto.setOpenaiModel("mock-chat");
        dto.setOllamaBaseUrl("http://127.0.0.1:11434");
        dto.setOllamaModel("mock-local");
        dto.setRateLimitPerMinute(20);
        dto.setMemoryMaxMessages(12);
        dto.setMemoryTtlMinutes(120L);
        assertThrows(BusinessException.class, () -> service.updateConfig(dto));
        verify(mapper, never()).insert(any(AiRuntimeConfig.class));

        // 旧数据中 NULL 表示继承环境配置，仅允许原服务地址继承。
        AiRuntimeConfig row = new AiRuntimeConfig();
        row.setVersion(1L);
        row.setOpenaiBaseUrl(dto.getOpenaiBaseUrl());
        when(mapper.selectSingleton()).thenReturn(row);
        ReflectionTestUtils.invokeMethod(service, "loadPersistedRuntimeConfig");
        assertEquals(dto.getOpenaiBaseUrl(), props.getOpenai().getBaseUrl());
        assertFalse(props.isOpenAiConfigured());
        assertFalse(service.testConnection("openai").isReachable());
        row.setVersion(2L);
        row.setOpenaiBaseUrl("https://API.EXAMPLE.COM:443/gateway/");
        ReflectionTestUtils.invokeMethod(service, "loadPersistedRuntimeConfig");
        assertEquals("unit-environment-key", props.getOpenai().getApiKey());
    }

    @Test
    void listAvailableModelsFetchesClassifiesCloudAndOllamaModelsWithUnsavedCredentials() throws Exception {
        HttpServer mockApi = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> observedAuth = new AtomicReference<>();
        mockApi.createContext("/v1/models", exchange -> {
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            observedAuth.set(auth);
            if (!"Bearer sk-unsaved-temp-key".equals(auth)) {
                exchange.sendResponseHeaders(401, -1);
                exchange.close();
                return;
            }
            byte[] body = "{\"data\":[{\"id\":\"deepseek-reasoner\"},{\"id\":\"deepseek-chat\"},{\"id\":\"text-embedding-3-small\"},{\"id\":\"bge-m3\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockApi.createContext("/api/tags", exchange -> {
            byte[] body = "{\"models\":[{\"name\":\"qwen2.5:14b\"},{\"name\":\"nomic-embed-text:latest\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockApi.start();
        try {
            String baseUrl = "http://127.0.0.1:" + mockApi.getAddress().getPort();
            AiProperties props = new AiProperties();
            AiProviderServiceImpl service = new AiProviderServiceImpl(
                    props, redisUtils, knowledgeService, userService, auditLogMapper,
                    openAiChatModel, ollamaChatModel);

            AiModelListRequestDTO cloudReq = new AiModelListRequestDTO();
            cloudReq.setProvider("openai");
            cloudReq.setBaseUrl(baseUrl);
            cloudReq.setApiKey("sk-unsaved-temp-key");
            AiModelListVO cloudRes = service.listAvailableModels(cloudReq);
            assertEquals("Bearer sk-unsaved-temp-key", observedAuth.get());
            assertEquals(List.of("deepseek-chat", "deepseek-reasoner"), cloudRes.getChatModels());
            assertEquals(List.of("bge-m3", "text-embedding-3-small"), cloudRes.getEmbeddingModels());
            assertEquals(4, cloudRes.getAllModels().size());
            assertFalse(props.isOpenAiConfigured(), "临时拉取模型不得将未保存密钥写入运行时配置");

            AiModelListRequestDTO ollamaReq = new AiModelListRequestDTO();
            ollamaReq.setProvider("ollama");
            ollamaReq.setBaseUrl(baseUrl);
            AiModelListVO ollamaRes = service.listAvailableModels(ollamaReq);
            assertEquals(List.of("qwen2.5:14b"), ollamaRes.getChatModels());
            assertEquals(List.of("nomic-embed-text:latest"), ollamaRes.getEmbeddingModels());

            // 鉴权失败、清空密钥或非法协议必须返回 400
            cloudReq.setApiKey("sk-wrong-key");
            assertThrows(BusinessException.class, () -> service.listAvailableModels(cloudReq));
            cloudReq.setApiKey("");
            cloudReq.setClearOpenaiApiKey(true);
            assertThrows(BusinessException.class, () -> service.listAvailableModels(cloudReq));
            ollamaReq.setBaseUrl("ftp://invalid.local");
            assertThrows(BusinessException.class, () -> service.listAvailableModels(ollamaReq));
        } finally {
            mockApi.stop(0);
        }
    }

    @Test
    void testConnectionSupportsUnsavedDraftAndIsolatesSavedKeyByEndpoint() throws Exception {
        HttpServer mockApi = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> observedAuth = new AtomicReference<>();
        mockApi.createContext("/v1/models", exchange -> {
            observedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"data\":[{\"id\":\"draft-chat-model\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockApi.createContext("/api/tags", exchange -> {
            byte[] body = "{\"models\":[{\"name\":\"qwen2.5:14b\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockApi.start();
        try {
            String draftUrl = "http://127.0.0.1:" + mockApi.getAddress().getPort();
            AiProperties props = new AiProperties();
            props.getOpenai().setBaseUrl("https://saved.example.com");
            props.getOpenai().setApiKey("sk-saved-secret");
            props.getOpenai().setModel("saved-model");
            AiProviderServiceImpl service = new AiProviderServiceImpl(
                    props, redisUtils, knowledgeService, userService, auditLogMapper,
                    openAiChatModel, ollamaChatModel);

            // 更换在线地址且未填新密钥时，严禁把已保存密钥发往新主机
            AiConnectionTestDTO crossHostNoKey = new AiConnectionTestDTO();
            crossHostNoKey.setProvider("openai");
            crossHostNoKey.setBaseUrl(draftUrl);
            crossHostNoKey.setModel("draft-chat-model");
            assertThrows(BusinessException.class, () -> service.testConnection(crossHostNoKey));

            // 携带临时密钥试测成功且不得污染线上运行时配置
            AiConnectionTestDTO draftCloud = new AiConnectionTestDTO();
            draftCloud.setProvider("openai");
            draftCloud.setBaseUrl(draftUrl);
            draftCloud.setApiKey("sk-draft-probe");
            draftCloud.setModel("draft-chat-model");
            AiConnectionTestVO cloudRes = service.testConnection(draftCloud);
            assertTrue(cloudRes.isReachable());
            assertTrue(cloudRes.isModelReady());
            assertEquals("Bearer sk-draft-probe", observedAuth.get());
            assertEquals("https://saved.example.com", props.getOpenai().getBaseUrl());
            assertEquals("sk-saved-secret", props.getOpenai().getApiKey());

            // 本地 Ollama 草稿直测
            AiConnectionTestDTO draftOllama = new AiConnectionTestDTO();
            draftOllama.setProvider("ollama");
            draftOllama.setBaseUrl(draftUrl);
            draftOllama.setModel("qwen2.5:14b");
            AiConnectionTestVO ollamaRes = service.testConnection(draftOllama);
            assertTrue(ollamaRes.isReachable());
            assertTrue(ollamaRes.isModelReady());
        } finally {
            mockApi.stop(0);
        }
    }

    @Test
    void listAuditLogsClampsLimitAndReturnsMappedRecords() {
        AiProperties props = new AiProperties();
        AiProviderServiceImpl service = new AiProviderServiceImpl(
                props, redisUtils, knowledgeService, userService, auditLogMapper,
                openAiChatModel, ollamaChatModel);
        List<AiAuditLogVO> sample = List.of(
                new AiAuditLogVO(10L, 1L, "系统管理员", "UPDATE_CONFIG", "更新 AI 运行参数", LocalDateTime.now())
        );
        when(auditLogMapper.selectRecentAiActionLogs(50)).thenReturn(sample);
        when(auditLogMapper.selectRecentAiActionLogs(10)).thenReturn(sample);

        assertEquals(1, service.listAuditLogs(999).size());
        verify(auditLogMapper).selectRecentAiActionLogs(50);

        assertEquals(1, service.listAuditLogs(0).size());
        verify(auditLogMapper).selectRecentAiActionLogs(10);
    }

    private Device makeDevice(Long id, String slug, String name, String brand, String category, String price) {
        Device d = new Device();
        d.setId(id);
        d.setSlug(slug);
        d.setName(name);
        d.setBrand(brand);
        d.setCategory(category);
        d.setPrice(price);
        return d;
    }

}
