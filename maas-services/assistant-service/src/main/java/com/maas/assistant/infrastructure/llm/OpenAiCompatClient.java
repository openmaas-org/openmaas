/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.assistant.app.port.LlmClient;
import com.maas.assistant.app.port.LlmMessage;
import com.maas.assistant.app.port.LlmOptions;
import com.maas.assistant.app.port.LlmResult;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * OpenAI 兼容大模型客户端（SSE 流式）。
 *
 * <p>分层：infrastructure。调用 {@code POST {baseUrl}/chat/completions}，
 * 解析 `data:` 增量与 usage。</p>
 */
@Component
public class OpenAiCompatClient implements LlmClient {

    private static final String DATA_PREFIX = "data:";
    private static final String DONE = "[DONE]";

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OpenAiCompatClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public LlmResult stream(List<LlmMessage> messages, LlmOptions options, Consumer<String> onDelta) {
        if (options.apiKey() == null || options.apiKey().isBlank()) {
            throw new LlmException("未配置 API Key");
        }
        long start = System.currentTimeMillis();
        int[] usage = {0, 0};
        try {
            HttpResponse<Stream<String>> response = httpClient.send(buildRequest(options, messages),
                    HttpResponse.BodyHandlers.ofLines());
            if (response.statusCode() >= 400) {
                throw new LlmException("大模型返回 HTTP " + response.statusCode());
            }
            response.body().forEach(line -> handleLine(line, onDelta, usage));
        } catch (LlmException ex) {
            throw ex;
        } catch (Exception ex) {
            Thread.currentThread().interrupt();
            throw new LlmException("大模型调用失败: " + ex.getMessage(), ex);
        }
        return new LlmResult(usage[0], usage[1], System.currentTimeMillis() - start);
    }

    private HttpRequest buildRequest(LlmOptions options, List<LlmMessage> messages) throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", options.model());
        body.put("stream", true);
        body.putObject("stream_options").put("include_usage", true);
        if (options.temperature() != null) {
            body.put("temperature", options.temperature());
        }
        if (options.maxTokens() != null) {
            body.put("max_tokens", options.maxTokens());
        }
        ArrayNode array = body.putArray("messages");
        for (LlmMessage message : messages) {
            array.addObject().put("role", message.role()).put("content", message.content());
        }
        return HttpRequest.newBuilder(URI.create(trimUrl(options.baseUrl()) + "/chat/completions"))
                .timeout(Duration.ofSeconds(180))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + options.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
    }

    /** 处理单行 SSE：提取增量内容与 usage。 */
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

    private static String trimUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new LlmException("未配置 baseUrl");
        }
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
