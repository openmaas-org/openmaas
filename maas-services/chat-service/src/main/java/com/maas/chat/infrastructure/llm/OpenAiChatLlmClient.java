/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.chat.app.port.ChatLlmClient;
import com.maas.chat.app.port.ChatLlmException;
import com.maas.chat.app.port.ChatLlmMessage;
import com.maas.chat.app.port.ChatLlmOptions;
import com.maas.chat.app.port.ChatLlmResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** OpenAI 兼容 LLM 客户端（SSE 流式）。 */
@Component
public class OpenAiChatLlmClient implements ChatLlmClient {

    private static final String DATA_PREFIX = "data:";
    private static final String DONE = "[DONE]";

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final int timeoutSeconds;

    public OpenAiChatLlmClient(ObjectMapper objectMapper,
                               @Value("${maas.chat.llm-timeout-seconds:90}") int timeoutSeconds) {
        this.objectMapper = objectMapper;
        this.timeoutSeconds = Math.max(10, timeoutSeconds);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public ChatLlmResult stream(List<ChatLlmMessage> messages, ChatLlmOptions options,
                                Consumer<String> onDelta) {
        if (options.baseUrl() == null || options.baseUrl().isBlank()) {
            throw new ChatLlmException("未配置对话模型 baseUrl", true);
        }
        if (options.apiKey() == null || options.apiKey().isBlank()) {
            throw new ChatLlmException("未配置对话模型 API Key", true);
        }
        long start = System.currentTimeMillis();
        int[] usage = {0, 0};
        try {
            HttpResponse<Stream<String>> response = httpClient.send(buildRequest(messages, options),
                    HttpResponse.BodyHandlers.ofLines());
            if (response.statusCode() >= 400) {
                String body = response.body().limit(20).collect(Collectors.joining("\n"));
                String endpoint = trimUrl(options.baseUrl()) + "/chat/completions";
                throw new ChatLlmException("对话模型返回 HTTP " + response.statusCode()
                        + "，endpoint=" + endpoint + "，response=" + truncate(body));
            }
            response.body().forEach(line -> handleLine(line, onDelta, usage));
        } catch (ChatLlmException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ChatLlmException("对话模型调用被中断", ex);
        } catch (Exception ex) {
            throw new ChatLlmException("对话模型调用失败: " + ex.getMessage(), ex);
        }
        return new ChatLlmResult(usage[0], usage[1], System.currentTimeMillis() - start,
                options.model());
    }

    private HttpRequest buildRequest(List<ChatLlmMessage> messages, ChatLlmOptions options)
            throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", options.model());
        body.put("stream", true);
        body.putObject("stream_options").put("include_usage", true);
        if (options.temperature() != null) {
            body.put("temperature", options.temperature().doubleValue());
        }
        if (options.maxTokens() != null) {
            body.put("max_tokens", options.maxTokens());
        }
        ArrayNode array = body.putArray("messages");
        for (ChatLlmMessage message : messages) {
            array.addObject().put("role", message.role()).put("content", message.content());
        }
        return HttpRequest.newBuilder(URI.create(trimUrl(options.baseUrl()) + "/chat/completions"))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + options.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
    }

    private void handleLine(String line, Consumer<String> onDelta, int[] usage) {
        if (line == null || !line.startsWith(DATA_PREFIX)) {
            return;
        }
        String data = line.substring(DATA_PREFIX.length()).trim();
        if (data.isEmpty() || DONE.equals(data)) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(data);
            JsonNode content = node.path("choices").path(0).path("delta").path("content");
            if (content.isTextual() && !content.asText().isEmpty()) {
                onDelta.accept(content.asText());
            }
            JsonNode usageNode = node.path("usage");
            if (usageNode.isObject()) {
                usage[0] = usageNode.path("prompt_tokens").asInt(usage[0]);
                usage[1] = usageNode.path("completion_tokens").asInt(usage[1]);
            }
        } catch (Exception ignored) {
            // 单行解析失败不影响后续增量
        }
    }

    private static String truncate(String value) {
        if (value == null || value.isBlank()) {
            return "empty";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() > 500 ? normalized.substring(0, 500) : normalized;
    }

    private static String trimUrl(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
