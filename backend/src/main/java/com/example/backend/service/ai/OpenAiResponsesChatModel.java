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
 * OpenAI Responses API（/v1/responses）适配器：完整实现 Spring AI ChatModel 同步/SSE 流式对话与多轮 Tool Calling，
 * 兼容官方 OpenAI Responses 与第三方中转网关，且避免发送推理模型不支持的 temperature 字段。
 */
@Slf4j
public class OpenAiResponsesChatModel implements ChatModel {

    private static final int MAX_TOOL_ROUNDS = 6;

    private final URI endpointUri;
    private final String apiKey;
    private final String model;
    private final Duration readTimeout;
    private final HttpClient httpClient;
    private final ToolCallingManager toolCallingManager;
    private final ObjectMapper json = new ObjectMapper();

    public OpenAiResponsesChatModel(String baseUrl, String apiKey, String model, Duration connectTimeout, Duration readTimeout) {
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
        if (normalized.endsWith("/responses")) {
            return normalized;
        }
        return normalized.endsWith("/v1") ? normalized + "/responses" : normalized + "/v1/responses";
    }

    @Override
    public ChatOptions getOptions() {
        return DefaultToolCallingChatOptions.builder().model(model).build();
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
                throw new RuntimeException(extractErrorMessage("OpenAI Responses", response.statusCode(), response.body()));
            }
            return parseCompletedResponse(json.readTree(response.body()));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("OpenAI Responses 请求被中断", ex);
        } catch (IOException ex) {
            throw new RuntimeException("调用 OpenAI Responses 接口失败: " + ex.getMessage(), ex);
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
                throw new RuntimeException(extractErrorMessage("OpenAI Responses", response.statusCode(), errBody));
            }
            StringBuilder textOut = new StringBuilder();
            Map<String, ToolCallDraft> toolDrafts = new LinkedHashMap<>();
            List<AssistantMessage.ToolCall> fallbackCalls = new ArrayList<>();
            String fallbackCompletedText = "";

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
                                String completedText = processSsePayload(
                                        currentEvent, rawData, textOut, toolDrafts, fallbackCalls, sink, cancelled);
                                if (!completedText.isEmpty()) {
                                    fallbackCompletedText = completedText;
                                }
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
                        String completedText = processSsePayload(
                                currentEvent, rawData, textOut, toolDrafts, fallbackCalls, sink, cancelled);
                        if (!completedText.isEmpty()) {
                            fallbackCompletedText = completedText;
                        }
                    }
                }
            }

            if (textOut.isEmpty() && !fallbackCompletedText.isEmpty() && !cancelled.get()) {
                textOut.append(fallbackCompletedText);
                sink.next(new ChatResponse(List.of(new Generation(new AssistantMessage(fallbackCompletedText)))));
            }

            List<AssistantMessage.ToolCall> resolvedCalls = new ArrayList<>();
            for (ToolCallDraft draft : toolDrafts.values()) {
                if (draft.name != null && !draft.name.isBlank()) {
                    String args = draft.args.toString().trim();
                    resolvedCalls.add(new AssistantMessage.ToolCall(
                            draft.callId == null || draft.callId.isBlank() ? "call_" + UUID.randomUUID() : draft.callId,
                            "function",
                            draft.name,
                            args.isEmpty() ? "{}" : args
                    ));
                }
            }
            if (resolvedCalls.isEmpty() && !fallbackCalls.isEmpty()) {
                resolvedCalls.addAll(fallbackCalls);
            }
            return new TurnOutcome(textOut.toString(), resolvedCalls);
        }
    }

    private String processSsePayload(
            String eventName,
            String rawJson,
            StringBuilder textOut,
            Map<String, ToolCallDraft> toolDrafts,
            List<AssistantMessage.ToolCall> fallbackCalls,
            FluxSink<ChatResponse> sink,
            AtomicBoolean cancelled) {
        JsonNode node;
        try {
            node = json.readTree(rawJson);
        } catch (Exception ex) {
            return "";
        }
        String type = node.path("type").asText(eventName);
        switch (type) {
            case "response.output_text.delta" -> {
                String delta = node.path("delta").asText("");
                if (!delta.isEmpty() && !cancelled.get()) {
                    textOut.append(delta);
                    sink.next(new ChatResponse(List.of(new Generation(new AssistantMessage(delta)))));
                }
            }
            case "response.output_item.added" -> {
                JsonNode item = node.path("item");
                if ("function_call".equals(item.path("type").asText(""))) {
                    String key = toolDraftKey(item.path("id").asText(""), node.path("output_index").asText("0"));
                    ToolCallDraft draft = toolDrafts.computeIfAbsent(key, k -> new ToolCallDraft());
                    draft.callId = firstNonBlank(item.path("call_id").asText(""), item.path("id").asText(""));
                    draft.name = item.path("name").asText("");
                    String initialArgs = item.path("arguments").asText("");
                    if (!initialArgs.isEmpty() && draft.args.isEmpty()) {
                        draft.args.append(initialArgs);
                    }
                }
            }
            case "response.function_call_arguments.delta" -> {
                String key = toolDraftKey(node.path("item_id").asText(""), node.path("output_index").asText("0"));
                ToolCallDraft draft = toolDrafts.computeIfAbsent(key, k -> new ToolCallDraft());
                String delta = node.path("delta").asText("");
                if (!delta.isEmpty()) {
                    draft.args.append(delta);
                }
            }
            case "response.function_call_arguments.done" -> {
                String key = toolDraftKey(node.path("item_id").asText(""), node.path("output_index").asText("0"));
                ToolCallDraft draft = toolDrafts.computeIfAbsent(key, k -> new ToolCallDraft());
                String fullArgs = node.path("arguments").asText("");
                if (!fullArgs.isEmpty()) {
                    draft.args.setLength(0);
                    draft.args.append(fullArgs);
                }
                if (draft.name == null || draft.name.isBlank()) {
                    draft.name = node.path("name").asText("");
                }
            }
            case "response.output_item.done" -> {
                JsonNode item = node.path("item");
                if ("function_call".equals(item.path("type").asText(""))) {
                    String key = toolDraftKey(item.path("id").asText(""), node.path("output_index").asText("0"));
                    ToolCallDraft draft = toolDrafts.computeIfAbsent(key, k -> new ToolCallDraft());
                    draft.callId = firstNonBlank(item.path("call_id").asText(""), draft.callId, item.path("id").asText(""));
                    draft.name = firstNonBlank(item.path("name").asText(""), draft.name);
                    String fullArgs = item.path("arguments").asText("");
                    if (!fullArgs.isEmpty()) {
                        draft.args.setLength(0);
                        draft.args.append(fullArgs);
                    }
                }
            }
            case "response.completed" -> {
                TurnOutcome completed = parseCompletedResponse(node.path("response"));
                if (!completed.toolCalls.isEmpty()) {
                    fallbackCalls.clear();
                    fallbackCalls.addAll(completed.toolCalls);
                }
                return completed.text;
            }
            case "response.failed", "error" -> {
                String msg = firstNonBlank(
                        node.path("response").path("error").path("message").asText(""),
                        node.path("error").path("message").asText(""),
                        node.path("message").asText(""),
                        "OpenAI Responses 远端返回错误"
                );
                throw new RuntimeException(msg);
            }
            default -> {
            }
        }
        return "";
    }

    private TurnOutcome parseCompletedResponse(JsonNode root) {
        StringBuilder text = new StringBuilder();
        List<AssistantMessage.ToolCall> toolCalls = new ArrayList<>();
        JsonNode output = root.path("output");
        if (output.isArray()) {
            for (JsonNode item : output) {
                String itemType = item.path("type").asText("");
                if ("message".equals(itemType)) {
                    JsonNode content = item.path("content");
                    if (content.isArray()) {
                        for (JsonNode part : content) {
                            String partType = part.path("type").asText("");
                            if ("output_text".equals(partType) || "text".equals(partType)) {
                                text.append(part.path("text").asText(""));
                            }
                        }
                    }
                } else if ("function_call".equals(itemType)) {
                    String callId = firstNonBlank(item.path("call_id").asText(""), item.path("id").asText(""));
                    String name = item.path("name").asText("");
                    String args = item.path("arguments").asText("{}");
                    if (!name.isBlank()) {
                        toolCalls.add(new AssistantMessage.ToolCall(
                                callId.isBlank() ? "call_" + UUID.randomUUID() : callId,
                                "function",
                                name,
                                args.isBlank() ? "{}" : args
                        ));
                    }
                }
            }
        }
        if (text.isEmpty() && root.path("output_text").isTextual()) {
            text.append(root.path("output_text").asText(""));
        }
        return new TurnOutcome(text.toString(), toolCalls);
    }

    private String buildRequestPayload(Prompt prompt, List<ToolDefinition> tools, boolean stream) {
        StringBuilder instructions = new StringBuilder();
        List<Map<String, Object>> inputItems = new ArrayList<>();

        for (Message msg : prompt.getInstructions()) {
            MessageType type = msg.getMessageType();
            if (type == MessageType.SYSTEM) {
                String text = msg.getText();
                if (text != null && !text.isBlank()) {
                    if (!instructions.isEmpty()) {
                        instructions.append("\n\n");
                    }
                    instructions.append(text.trim());
                }
            } else if (type == MessageType.USER) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("type", "message");
                item.put("role", "user");
                item.put("content", msg.getText() == null ? "" : msg.getText());
                inputItems.add(item);
            } else if (type == MessageType.ASSISTANT && msg instanceof AssistantMessage assistant) {
                String text = assistant.getText();
                if (text != null && !text.isBlank()) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("type", "message");
                    item.put("role", "assistant");
                    item.put("content", text);
                    inputItems.add(item);
                }
                if (assistant.hasToolCalls()) {
                    for (AssistantMessage.ToolCall call : assistant.getToolCalls()) {
                        Map<String, Object> callItem = new LinkedHashMap<>();
                        callItem.put("type", "function_call");
                        callItem.put("call_id", call.id());
                        callItem.put("name", call.name());
                        callItem.put("arguments", call.arguments() == null || call.arguments().isBlank() ? "{}" : call.arguments());
                        inputItems.add(callItem);
                    }
                }
            } else if (type == MessageType.TOOL && msg instanceof ToolResponseMessage toolMsg) {
                for (ToolResponseMessage.ToolResponse resp : toolMsg.getResponses()) {
                    Map<String, Object> outItem = new LinkedHashMap<>();
                    outItem.put("type", "function_call_output");
                    outItem.put("call_id", resp.id());
                    outItem.put("output", resp.responseData() == null ? "" : resp.responseData());
                    inputItems.add(outItem);
                }
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        String effectiveModel = resolveModelName(prompt);
        body.put("model", effectiveModel);
        if (!instructions.isEmpty()) {
            body.put("instructions", instructions.toString());
        }
        body.put("input", inputItems);
        if (!tools.isEmpty()) {
            List<Map<String, Object>> toolList = new ArrayList<>(tools.size());
            for (ToolDefinition def : tools) {
                Map<String, Object> tool = new LinkedHashMap<>();
                tool.put("type", "function");
                tool.put("name", def.name());
                tool.put("description", def.description() == null ? "" : def.description());
                tool.put("parameters", parseSchemaNode(def.inputSchema()));
                toolList.add(tool);
            }
            body.put("tools", toolList);
        }
        body.put("stream", stream);
        return json.writeValueAsString(body);
    }

    private HttpRequest buildHttpRequest(String payload, String accept) {
        return HttpRequest.newBuilder(endpointUri)
                .timeout(readTimeout)
                .header("Authorization", "Bearer " + apiKey)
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

    private String toolDraftKey(String itemId, String outputIndex) {
        return itemId != null && !itemId.isBlank() ? itemId : "idx:" + outputIndex;
    }

    private String firstNonBlank(String... candidates) {
        for (String item : candidates) {
            if (item != null && !item.isBlank()) {
                return item.trim();
            }
        }
        return "";
    }

    private static final class ToolCallDraft {
        String callId = "";
        String name = "";
        final StringBuilder args = new StringBuilder();
    }

    private record TurnOutcome(String text, List<AssistantMessage.ToolCall> toolCalls) {}

}
