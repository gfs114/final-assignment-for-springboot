package com.example.backend;

import com.example.backend.config.AiConfig;
import com.example.backend.config.AiProperties;
import com.example.backend.dto.AiConnectionTestDTO;
import com.example.backend.dto.AiModelListRequestDTO;
import com.example.backend.mapper.AiAuditLogMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.UserService;
import com.example.backend.service.ai.AnthropicMessagesChatModel;
import com.example.backend.service.ai.OpenAiResponsesChatModel;
import com.example.backend.service.impl.AiProviderServiceImpl;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.AiConnectionTestVO;
import com.example.backend.vo.AiModelListVO;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/** 多协议在线 AI 适配器（OpenAI Responses / Anthropic Messages）流式与工具调用回归测试。 */
class AiMultiProtocolChatModelUnitTest {

    static class MockDeviceTool {
        @Tool(description = "按名称查询设备参考报价")
        public String lookupPrice(@ToolParam(description = "设备型号") String name) {
            return name + " 官方起售价为 4999 元";
        }
    }

    @Test
    void openAiResponsesSupportsStreamingAndMultiTurnToolCalling() throws Exception {
        AtomicInteger round = new AtomicInteger();
        AtomicReference<String> secondRequestBody = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/responses", exchange -> {
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int turn = round.incrementAndGet();
            String sse;
            if (turn == 1) {
                sse = """
                        event: response.output_item.added
                        data: {"type":"response.output_item.added","output_index":0,"item":{"id":"fc_1","type":"function_call","call_id":"call_price_1","name":"lookupPrice","arguments":""}}

                        event: response.function_call_arguments.delta
                        data: {"type":"response.function_call_arguments.delta","item_id":"fc_1","output_index":0,"delta":"{\\"name\\":\\"Xiaomi 15\\"}"}

                        event: response.output_item.done
                        data: {"type":"response.output_item.done","output_index":0,"item":{"id":"fc_1","type":"function_call","call_id":"call_price_1","name":"lookupPrice","arguments":"{\\"name\\":\\"Xiaomi 15\\"}"}}

                        event: response.completed
                        data: {"type":"response.completed","response":{"id":"resp_1","output":[]}}

                        """;
            } else {
                secondRequestBody.set(reqBody);
                sse = """
                        event: response.output_text.delta
                        data: {"type":"response.output_text.delta","delta":"Xiaomi 15 起售价为 "}

                        event: response.output_text.delta
                        data: {"type":"response.output_text.delta","delta":"4999 元。"}

                        event: response.completed
                        data: {"type":"response.completed","response":{"id":"resp_2","output":[]}}

                        """;
            }
            byte[] bytes = sse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            ChatModel model = AiConfig.createOnlineChatModel("responses", base, "sk-resp-test", "gpt-5.2", Duration.ofSeconds(10));
            assertTrue(model instanceof OpenAiResponsesChatModel);

            List<String> chunks = ChatClient.builder(model).build()
                    .prompt()
                    .system("你是数码助手")
                    .user("帮我查 Xiaomi 15 价格")
                    .tools(new MockDeviceTool())
                    .stream()
                    .content()
                    .collectList()
                    .block(Duration.ofSeconds(10));

            String combined = String.join("", chunks == null ? List.of() : chunks);
            assertEquals("Xiaomi 15 起售价为 4999 元。", combined);
            assertEquals(2, round.get());
            assertTrue(secondRequestBody.get().contains("function_call_output"));
            assertTrue(secondRequestBody.get().contains("4999"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void anthropicMessagesSupportsStreamingToolCallingAndAuthHeaders() throws Exception {
        AtomicInteger round = new AtomicInteger();
        AtomicReference<String> receivedApiKey = new AtomicReference<>();
        AtomicReference<String> receivedVersion = new AtomicReference<>();
        AtomicReference<String> secondRequestBody = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            receivedApiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            receivedVersion.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int turn = round.incrementAndGet();
            String sse;
            if (turn == 1) {
                sse = """
                        event: content_block_start
                        data: {"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"toolu_1","name":"lookupPrice","input":{}}}

                        event: content_block_delta
                        data: {"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\\"name\\":\\"Find X8\\"}"}}

                        event: content_block_stop
                        data: {"type":"content_block_stop","index":0}

                        event: message_stop
                        data: {"type":"message_stop"}

                        """;
            } else {
                secondRequestBody.set(reqBody);
                sse = """
                        event: content_block_start
                        data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

                        event: content_block_delta
                        data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Find X8 报价 "}}

                        event: content_block_delta
                        data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"4999 元。"}}

                        event: message_stop
                        data: {"type":"message_stop"}

                        """;
            }
            byte[] bytes = sse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            ChatModel model = AiConfig.createOnlineChatModel("anthropic", base, "sk-ant-test", "claude-sonnet-4-5", Duration.ofSeconds(10));
            assertTrue(model instanceof AnthropicMessagesChatModel);

            List<String> chunks = ChatClient.builder(model).build()
                    .prompt()
                    .system("你是数码助手")
                    .user("帮我查 Find X8 价格")
                    .tools(new MockDeviceTool())
                    .stream()
                    .content()
                    .collectList()
                    .block(Duration.ofSeconds(10));

            String combined = String.join("", chunks == null ? List.of() : chunks);
            assertEquals("Find X8 报价 4999 元。", combined);
            assertEquals("sk-ant-test", receivedApiKey.get());
            assertEquals(AnthropicMessagesChatModel.ANTHROPIC_VERSION, receivedVersion.get());
            assertEquals(2, round.get());
            assertTrue(secondRequestBody.get().contains("tool_result"));
            assertTrue(secondRequestBody.get().contains("4999"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void anthropicProbeAndModelFetchSendAnthropicHeaders() throws Exception {
        AtomicReference<String> modelsKeyHeader = new AtomicReference<>();
        AtomicReference<String> modelsVersionHeader = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            modelsKeyHeader.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            modelsVersionHeader.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            byte[] bytes = "{\"data\":[{\"id\":\"claude-sonnet-4-5\"},{\"id\":\"claude-haiku-4-5\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            AiProperties props = new AiProperties();
            AiProviderServiceImpl service = new AiProviderServiceImpl(
                    props, mock(RedisUtils.class), mock(AiKnowledgeService.class),
                    mock(UserService.class), mock(AiAuditLogMapper.class),
                    mock(ChatModel.class), mock(ChatModel.class));

            AiModelListRequestDTO listReq = new AiModelListRequestDTO();
            listReq.setProvider("openai");
            listReq.setBaseUrl(base);
            listReq.setApiProtocol("anthropic");
            listReq.setApiKey("sk-ant-probe");

            AiModelListVO listVo = service.listAvailableModels(listReq);
            assertEquals("sk-ant-probe", modelsKeyHeader.get());
            assertEquals(AnthropicMessagesChatModel.ANTHROPIC_VERSION, modelsVersionHeader.get());
            assertTrue(listVo.getChatModels().contains("claude-sonnet-4-5"));

            AiConnectionTestDTO testReq = new AiConnectionTestDTO();
            testReq.setProvider("openai");
            testReq.setBaseUrl(base);
            testReq.setApiProtocol("anthropic");
            testReq.setApiKey("sk-ant-probe");
            testReq.setModel("claude-sonnet-4-5");

            AiConnectionTestVO testVo = service.testConnection(testReq);
            assertTrue(testVo.isReachable());
            assertTrue(testVo.isModelReady());
        } finally {
            server.stop(0);
        }
    }

}
