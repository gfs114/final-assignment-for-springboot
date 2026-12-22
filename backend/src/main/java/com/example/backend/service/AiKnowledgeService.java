package com.example.backend.service;

import com.example.backend.vo.AiRagRebuildVO;
import org.springframework.ai.embedding.EmbeddingModel;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 混合 RAG 知识库服务：支持 SimpleVectorStore 向量语义检索与无 Embedding 自动降级关键词检索。 */
public interface AiKnowledgeService {

    record KnowledgeHit(String title, String sourceType, String url, String content) {
    }

    /** 只读索引状态快照，供公开状态和后台概览读取，不触发知识库重建。 */
    record KnowledgeStatus(String ragMode, int documentCount, LocalDateTime updatedAt, boolean initialized) {
    }

    /** 分阶段索引构建句柄：先在事务外构建，待审计事务提交后再原子发布内存与磁盘索引；过期任务返回 false 并跳过。 */
    interface PreparedIndex {
        AiRagRebuildVO summary();

        boolean publish();
    }

    List<KnowledgeHit> search(String query, int topK);

    List<KnowledgeHit> search(String query, int topK, String activeProvider);

    PreparedIndex prepareRebuild(String activeProvider);

    AiRagRebuildVO rebuildIndex();

    AiRagRebuildVO rebuildIndex(String activeProvider);

    void invalidateIndex();

    /** 运行时热更新向量模型引用并失效内存索引，确保后台修改 Embedding 参数后立即生效。 */
    default void refreshEmbeddingModels(Optional<EmbeddingModel> openAiEmbeddingModel,
                                        Optional<EmbeddingModel> ollamaEmbeddingModel) {
    }

    KnowledgeStatus getStatusSnapshot(String activeProvider);

    String getRagMode();

    int getDocumentCount();

    LocalDateTime getUpdatedAt();

}
