/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.eval.domain.port.InferenceClient;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * 基于 HTTP 的推理客户端（OpenAI 兼容）。
 *
 * <p>分层：infrastructure。POST {endpointUrl}/chat/completions。</p>
 */
@Component
public class HttpInferenceClient implements InferenceClient {

    private static final int MAX_ATTEMPTS = 2;

    private final ObjectMapper objectMapper;
    private final RestClient client;

    public HttpInferenceClient(ObjectMapper objectMapper,
                               @Value("${maas.eval.inference-timeout-seconds:60}") long timeoutSeconds) {
        this.objectMapper = objectMapper;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public String complete(String endpointUrl, String input) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", "local");
        ArrayNode messages = payload.putArray("messages");
        messages.addObject().put("role", "user").put("content", input);
        Exception last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                // 使用字符串请求体，避免 JDK HttpClient 对 ObjectNode 采用 chunked/h2c 传输。
                String response = client.post().uri(endpointUrl + "/chat/completions")
                        .header("Content-Type", "application/json")
                        .header("Connection", "close")
                        .body(objectMapper.writeValueAsString(payload))
                        .retrieve()
                        .body(String.class);
                JsonNode root = objectMapper.readTree(response);
                return root.path("choices").path(0).path("message").path("content").asText("");
            } catch (Exception ex) {
                last = ex;
                if (attempt < MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(200L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        throw new IllegalStateException("inference request failed: "
                + (last == null ? "unknown" : last.getMessage()), last);
    }
}
