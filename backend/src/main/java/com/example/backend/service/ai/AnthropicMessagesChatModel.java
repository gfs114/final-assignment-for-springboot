package com.example.backend.service.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Anthropic Messages API（/v1/messages）适配器：完整实现 Spring AI ChatModel 同步/SSE 流式对话与多轮 Tool Calling，
 * 使用标准 x-api-key + anthropic-version 鉴权头，并自动合并连续同角色消息以满足 Anthropic 严格消息序列约束。
 */
@Slf4j
public class AnthropicMessagesChatModel implements ChatModel {

    public static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final int DEFAULT_MAX_TOKENS = 4096;
    private static final int MAX_TOOL_ROUNDS = 6;

    private final URI endpointUri;
    private final String apiKey;
    private final String model;
    private final Duration readTimeout;
    private final HttpClient httpClient;
    private final ToolCallingManager toolCallingManager;
    private final ObjectMapper json = new ObjectMapper();

    public AnthropicMessagesChatModel(String baseUrl, String apiKey, String model, Duration connectTimeout, Duration readTimeout) {
        this.endpointUri = URI.create(resolveEndpoint(baseUrl));
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null ? "" : model.trim();
        this.readTimeout = readTimeout == null ? Duration.ofSeconds(90) : readTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout == null ? Duration.ofSeconds(5) : connectTimeout)
                .build();
        this.toolCallingManager = ToolCallingManager.builder().build();
    }

    public static String resolveEndpoint(String baseUrl) {
        String normalized = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (normalized.endsWith("/messages")) {
            return normalized;
        }
        return normalized.endsWith("/v1") ? normalized + "/messages" : normalized + "/v1/messages";
    }

    @Override
    public ChatOptions getOptions() {
        return DefaultToolCallingChatOptions.builder().model(model).temperature(0.3).build();
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        Prompt currentPrompt = prompt;
        List<ToolDefinition> tools = resolveTools(currentPrompt);
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            TurnOutcome outcome = executeSyncTurn(currentPrompt, tools);
            if (!outcome.toolCalls.isEmpty() && currentPrompt.getOptions() instanceof ToolCallingChatOptions) {
                ChatResponse toolResponse = buildToolCallResponse(outcome.text, outcome.toolCalls);
                ToolExecutionResult exec = toolCallingManager.executeToolCalls(currentPrompt, toolResponse);
                if (exec.returnDirect()) {
                    return new ChatResponse(ToolExecutionResult.buildGenerations(exec));
                }
                currentPrompt = new Prompt(exec.conversationHistory(), currentPrompt.getOptions());
                continue;
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(outcome.text))));
        }
        return new ChatResponse(List.of(new Generation(new AssistantMessage("工具调用轮次超过上限，请精简问题后重试。"))));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.create(sink -> {
            AtomicBoolean cancelled = new AtomicBoolean(false);
            sink.onDispose(() -> cancelled.set(true));

            Schedulers.boundedElastic().schedule(() -> {
                try {
                    Prompt currentPrompt = prompt;
                    List<ToolDefinition> tools = resolveTools(currentPrompt);
                    for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
                        if (cancelled.get()) {
                            return;
                        }
                        TurnOutcome outcome = executeStreamTurn(currentPrompt, tools, sink, cancelled);
                        if (cancelled.get()) {
                            return;
                        }
                        if (!outcome.toolCalls.isEmpty() && currentPrompt.getOptions() instanceof ToolCallingChatOptions) {
                            ChatResponse toolResponse = buildToolCallResponse(outcome.text, outcome.toolCalls);
                            ToolExecutionResult exec = toolCallingManager.executeToolCalls(currentPrompt, toolResponse);
                            if (exec.returnDirect()) {
                                sink.next(new ChatResponse(ToolExecutionResult.buildGenerations(exec)));
                                sink.complete();
                                return;
                            }
                            currentPrompt = new Prompt(exec.conversationHistory(), currentPrompt.getOptions());
                            continue;
                        }
                        sink.complete();
                        return;
                    }
                    if (!cancelled.get()) {
                        sink.next(new ChatResponse(List.of(new Generation(new AssistantMessage("工具调用轮次超过上限，请精简问题后重试。")))));
                        sink.complete();
                    }
                } catch (Exception ex) {
                    if (!cancelled.get()) {
                        sink.error(ex);
                    }
                }
            });
        }, FluxSink.OverflowStrategy.BUFFER);
    }

    private TurnOutcome executeSyncTurn(Prompt prompt, List<ToolDefinition> tools) {
        try {
            String payload = buildRequestPayload(prompt, tools, false);
            HttpRequest request = buildHttpRequest(payload, "application/json");
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new RuntimeException(extractErrorMessage("Anthropic Messages", response.statusCode(), response.body()));
            }
            return parseSyncResponse(json.readTree(response.body()));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Anthropic Messages 请求被中断", ex);
        } catch (IOException ex) {
            throw new RuntimeException("调用 Anthropic Messages 接口失败: " + ex.getMessage(), ex);
        }
    }

    private TurnOutcome executeStreamTurn(Prompt prompt, List<ToolDefinition> tools,
                                          FluxSink<ChatResponse> sink, AtomicBoolean cancelled) throws Exception {
        String payload = buildRequestPayload(prompt, tools, true);
        HttpRequest request = buildHttpRequest(payload, "text/event-stream");
        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream bodyStream = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String errBody = new String(bodyStream.readAllBytes(), StandardCharsets.UTF_8);
                throw new RuntimeException(extractErrorMessage("Anthropic Messages", response.statusCode(), errBody));
            }
            StringBuilder textOut = new StringBuilder();
            Map<Integer, ToolBlockDraft> toolBlocks = new LinkedHashMap<>();

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(bodyStream, StandardCharsets.UTF_8))) {
                String currentEvent = "";
                StringBuilder dataBuffer = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (cancelled.get()) {
                        return new TurnOutcome(textOut.toString(), List.of());
                    }
                    if (line.isEmpty()) {
                        if (!dataBuffer.isEmpty()) {
                            String rawData = dataBuffer.toString().trim();
                            dataBuffer.setLength(0);
                            if (!rawData.isEmpty() && !"[DONE]".equals(rawData)) {
                                processSsePayload(currentEvent, rawData, textOut, toolBlocks, sink, cancelled);
                            }
                        }
                        currentEvent = "";
                        continue;
                    }
                    if (line.startsWith(":")) {
                        continue;
                    }
                    if (line.startsWith("event:")) {
                        currentEvent = line.substring(6).trim();
                    } else if (line.startsWith("data:")) {
                        if (!dataBuffer.isEmpty()) {
                            dataBuffer.append('\n');
                        }
                        dataBuffer.append(line.substring(5).trim());
                    }
                }
                if (!dataBuffer.isEmpty() && !cancelled.get()) {
                    String rawData = dataBuffer.toString().trim();
                    if (!rawData.isEmpty() && !"[DONE]".equals(rawData)) {
                        processSsePayload(currentEvent, rawData, textOut, toolBlocks, sink, cancelled);
                    }
                }
            }

            List<AssistantMessage.ToolCall> toolCalls = new ArrayList<>();
            for (ToolBlockDraft block : toolBlocks.values()) {
                if (block.name != null && !block.name.isBlank()) {
                    String args = block.inputJson.toString().trim();
                    if (args.isEmpty()) {
                        args = block.fallbackInputJson == null || block.fallbackInputJson.isBlank()
                                ? "{}" : block.fallbackInputJson;
                    }
                    toolCalls.add(new AssistantMessage.ToolCall(
                            block.id == null || block.id.isBlank() ? "toolu_" + UUID.randomUUID() : block.id,
                            "function",
                            block.name,
                            args
                    ));
                }
            }
            return new TurnOutcome(textOut.toString(), toolCalls);
        }
    }

    private void processSsePayload(
            String eventName,
            String rawJson,
            StringBuilder textOut,
            Map<Integer, ToolBlockDraft> toolBlocks,
            FluxSink<ChatResponse> sink,
            AtomicBoolean cancelled) {
        JsonNode node;
        try {
            node = json.readTree(rawJson);
        } catch (Exception ex) {
            return;
        }
        String type = node.path("type").asText(eventName);
        switch (type) {
            case "content_block_start" -> {
                int index = node.path("index").asInt(0);
                JsonNode block = node.path("content_block");
                String blockType = block.path("type").asText("");
                if ("tool_use".equals(blockType)) {
                    ToolBlockDraft draft = new ToolBlockDraft();
                    draft.id = block.path("id").asText("");
                    draft.name = block.path("name").asText("");
                    JsonNode initialInput = block.path("input");
                    if (initialInput.isObject() && !initialInput.isEmpty()) {
                        draft.fallbackInputJson = initialInput.toString();
                    }
                    toolBlocks.put(index, draft);
                } else if ("text".equals(blockType)) {
                    String text = block.path("text").asText("");
                    if (!text.isEmpty() && !cancelled.get()) {
                        textOut.append(text);
                        sink.next(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
                    }
                }
            }
            case "content_block_delta" -> {
                int index = node.path("index").asInt(0);
                JsonNode delta = node.path("delta");
                String deltaType = delta.path("type").asText("");
                if ("text_delta".equals(deltaType)) {
                    String chunk = delta.path("text").asText("");
                    if (!chunk.isEmpty() && !cancelled.get()) {
                        textOut.append(chunk);
                        sink.next(new ChatResponse(List.of(new Generation(new AssistantMessage(chunk)))));
                    }
                } else if ("input_json_delta".equals(deltaType)) {
                    ToolBlockDraft draft = toolBlocks.get(index);
                    if (draft != null) {
                        draft.inputJson.append(delta.path("partial_json").asText(""));
                    }
                }
            }
            case "error" -> {
                String msg = firstNonBlank(
                        node.path("error").path("message").asText(""),
                        node.path("message").asText(""),
                        "Anthropic 远端返回错误"
                );
                throw new RuntimeException(msg);
            }
            default -> {
            }
        }
    }

    private TurnOutcome parseSyncResponse(JsonNode root) {
        StringBuilder text = new StringBuilder();
        List<AssistantMessage.ToolCall> toolCalls = new ArrayList<>();
        JsonNode content = root.path("content");
        if (content.isArray()) {
            for (JsonNode block : content) {
                String blockType = block.path("type").asText("");
                if ("text".equals(blockType)) {
                    text.append(block.path("text").asText(""));
                } else if ("tool_use".equals(blockType)) {
                    String id = block.path("id").asText("");
                    String name = block.path("name").asText("");
                    JsonNode inputNode = block.path("input");
                    String argsJson = inputNode.isMissingNode() || inputNode.isNull() ? "{}" : inputNode.toString();
                    if (!name.isBlank()) {
                        toolCalls.add(new AssistantMessage.ToolCall(
                                id.isBlank() ? "toolu_" + UUID.randomUUID() : id,
                                "function",
                                name,
                                argsJson
                        ));
                    }
                }
            }
        }
        return new TurnOutcome(text.toString(), toolCalls);
    }

    private String buildRequestPayload(Prompt prompt, List<ToolDefinition> tools, boolean stream) {
        StringBuilder systemText = new StringBuilder();
        List<Map<String, Object>> messages = new ArrayList<>();

        for (Message msg : prompt.getInstructions()) {
            MessageType type = msg.getMessageType();
            if (type == MessageType.SYSTEM) {
                String text = msg.getText();
                if (text != null && !text.isBlank()) {
                    if (!systemText.isEmpty()) {
                        systemText.append("\n\n");
                    }
                    systemText.append(text.trim());
                }
            } else if (type == MessageType.USER) {
                Map<String, Object> block = new LinkedHashMap<>();
                block.put("type", "text");
                block.put("text", msg.getText() == null ? "" : msg.getText());
                appendCoalescedMessage(messages, "user", List.of(block));
            } else if (type == MessageType.ASSISTANT && msg instanceof AssistantMessage assistant) {
                List<Map<String, Object>> blocks = new ArrayList<>();
                String text = assistant.getText();
                if (text != null && !text.isBlank()) {
                    Map<String, Object> textBlock = new LinkedHashMap<>();
                    textBlock.put("type", "text");
                    textBlock.put("text", text);
                    blocks.add(textBlock);
                }
                if (assistant.hasToolCalls()) {
                    for (AssistantMessage.ToolCall call : assistant.getToolCalls()) {
                        Map<String, Object> useBlock = new LinkedHashMap<>();
                        useBlock.put("type", "tool_use");
                        useBlock.put("id", call.id());
                        useBlock.put("name", call.name());
                        useBlock.put("input", parseJsonObject(call.arguments()));
                        blocks.add(useBlock);
                    }
                }
                if (!blocks.isEmpty()) {
                    appendCoalescedMessage(messages, "assistant", blocks);
                }
            } else if (type == MessageType.TOOL && msg instanceof ToolResponseMessage toolMsg) {
                List<Map<String, Object>> blocks = new ArrayList<>();
                for (ToolResponseMessage.ToolResponse resp : toolMsg.getResponses()) {
                    Map<String, Object> resBlock = new LinkedHashMap<>();
                    resBlock.put("type", "tool_result");
                    resBlock.put("tool_use_id", resp.id());
                    resBlock.put("content", resp.responseData() == null ? "" : resp.responseData());
                    blocks.add(resBlock);
                }
                if (!blocks.isEmpty()) {
                    appendCoalescedMessage(messages, "user", blocks);
                }
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", resolveModelName(prompt));
        body.put("max_tokens", DEFAULT_MAX_TOKENS);
        if (!systemText.isEmpty()) {
            body.put("system", systemText.toString());
        }
        body.put("messages", messages);
        if (!tools.isEmpty()) {
            List<Map<String, Object>> toolList = new ArrayList<>(tools.size());
            for (ToolDefinition def : tools) {
                Map<String, Object> tool = new LinkedHashMap<>();
                tool.put("name", def.name());
                tool.put("description", def.description() == null ? "" : def.description());
                tool.put("input_schema", parseSchemaNode(def.inputSchema()));
                toolList.add(tool);
            }
            body.put("tools", toolList);
        }
        body.put("stream", stream);
        return json.writeValueAsString(body);
    }

    // Anthropic Messages 要求 user 与 assistant 严格交替，连续同角色消息自动合并到同一 content 数组。
    @SuppressWarnings("unchecked")
    private void appendCoalescedMessage(List<Map<String, Object>> messages, String role, List<Map<String, Object>> blocks) {
        if (!messages.isEmpty() && role.equals(messages.get(messages.size() - 1).get("role"))) {
            List<Map<String, Object>> existingBlocks = (List<Map<String, Object>>) messages.get(messages.size() - 1).get("content");
            existingBlocks.addAll(blocks);
            return;
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("role", role);
        entry.put("content", new ArrayList<>(blocks));
        messages.add(entry);
    }

    private HttpRequest buildHttpRequest(String payload, String accept) {
        return HttpRequest.newBuilder(endpointUri)
                .timeout(readTimeout)
                .header("x-api-key", apiKey)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .header("Content-Type", "application/json")
                .header("Accept", accept)
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
    }

    private List<ToolDefinition> resolveTools(Prompt prompt) {
        if (prompt.getOptions() instanceof ToolCallingChatOptions toolOptions) {
            return toolCallingManager.resolveToolDefinitions(toolOptions);
        }
        return List.of();
    }

    private String resolveModelName(Prompt prompt) {
        if (prompt.getOptions() != null && prompt.getOptions().getModel() != null && !prompt.getOptions().getModel().isBlank()) {
            return prompt.getOptions().getModel().trim();
        }
        return model;
    }

    private ChatResponse buildToolCallResponse(String text, List<AssistantMessage.ToolCall> calls) {
        AssistantMessage msg = AssistantMessage.builder()
                .content(text == null ? "" : text)
                .toolCalls(calls)
                .build();
        return new ChatResponse(List.of(new Generation(msg)));
    }

    private JsonNode parseSchemaNode(String rawSchema) {
        try {
            if (rawSchema != null && !rawSchema.isBlank()) {
                return json.readTree(rawSchema);
            }
        } catch (Exception ignored) {
        }
        return json.readTree("{\"type\":\"object\",\"properties\":{}}");
    }

    private JsonNode parseJsonObject(String rawJson) {
        try {
            if (rawJson != null && !rawJson.isBlank()) {
                JsonNode parsed = json.readTree(rawJson);
                if (parsed.isObject()) {
                    return parsed;
                }
            }
        } catch (Exception ignored) {
        }
        return json.readTree("{}");
    }

    private String extractErrorMessage(String label, int status, String body) {
        try {
            JsonNode root = json.readTree(body);
            String msg = firstNonBlank(root.path("error").path("message").asText(""), root.path("message").asText(""));
            if (!msg.isEmpty()) {
                return label + " HTTP " + status + ": " + msg;
            }
        } catch (Exception ignored) {
        }
        return label + " 接口返回 HTTP " + status;
    }

    private String firstNonBlank(String... candidates) {
        for (String item : candidates) {
            if (item != null && !item.isBlank()) {
                return item.trim();
            }
        }
        return "";
    }

    private static final class ToolBlockDraft {
        String id = "";
        String name = "";
        String fallbackInputJson = "";
        final StringBuilder inputJson = new StringBuilder();
    }

    private record TurnOutcome(String text, List<AssistantMessage.ToolCall> toolCalls) {}

}
