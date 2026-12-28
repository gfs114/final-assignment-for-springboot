package com.example.backend.service;

import com.example.backend.dto.AiConfigUpdateDTO;
import com.example.backend.dto.AiConnectionTestDTO;
import com.example.backend.dto.AiModelListRequestDTO;
import com.example.backend.vo.AiAdminConfigVO;
import com.example.backend.vo.AiAuditLogVO;
import com.example.backend.vo.AiConnectionTestVO;
import com.example.backend.vo.AiModelListVO;
import com.example.backend.vo.AiRagRebuildVO;
import com.example.backend.vo.AiStatusVO;
import org.springframework.ai.chat.model.ChatModel;

import java.util.List;

/** AI 运行时提供方路由服务：管理 openai 与 ollama 动态切换、运行参数热更新、连通性检测与管理员审计日志。 */
public interface AiProviderService {

    String PROVIDER_OPENAI = "openai";
    String PROVIDER_OLLAMA = "ollama";

    String getActiveProvider();

    /** 一次请求的引擎、模型和就绪状态来自同一个配置快照。 */
    record ActiveModel(String provider, String name, ChatModel model, boolean ready) {}

    ActiveModel resolveActiveModel();

    /** 按请求入队时固定的提供方解析模型与就绪状态，防止排队期间切换引擎导致跨引擎执行。 */
    ActiveModel resolveModelForProvider(String provider);

    AiStatusVO getPublicStatus();

    AiAdminConfigVO getAdminConfig();

    AiAdminConfigVO switchProvider(String provider);

    /** 更新并持久化 AI 运行参数（API Key 密文落库），事务提交后热更新内存配置与模型实例。 */
    AiAdminConfigVO updateConfig(AiConfigUpdateDTO dto);

    /** 探测指定（或当前生效）AI 引擎的网络连通性与模型可用状态，绝不泄漏密钥。 */
    AiConnectionTestVO testConnection(String provider);

    /** 支持使用表单未保存草稿（临时地址、密钥、模型）即时试测连通性，绝不落库或修改线上配置。 */
    AiConnectionTestVO testConnection(AiConnectionTestDTO dto);

    /** 从云端 OpenAI 兼容接口（/v1/models）或本地 Ollama（/api/tags）拉取可用模型清单。 */
    AiModelListVO listAvailableModels(AiModelListRequestDTO dto);

    /** 按当前生效引擎强制重建 RAG 知识库索引，并写入管理员操作审计日志。 */
    AiRagRebuildVO rebuildKnowledge();

    /** 查询最近若干条 AI 配置与知识库变更审计日志。 */
    List<AiAuditLogVO> listAuditLogs(int limit);

}
