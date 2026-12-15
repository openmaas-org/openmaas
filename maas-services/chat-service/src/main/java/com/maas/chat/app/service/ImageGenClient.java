/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/** serving imagegen 客户端。 */
@Service
public class ImageGenClient {

    private final RestClient client;

    public ImageGenClient(@Value("${maas.chat.serving-uri:http://serving-service:8085}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.client = RestClient.builder()
                .baseUrl(trim(baseUrl))
                .requestFactory(factory)
                .build();
    }

    /**
     * 创建 imagegen 任务。
     *
     * @param tenantId  租户 ID
     * @param userId    用户 ID
     * @param body      请求体
     * @param idemKey   幂等键
     * @return provider taskId
     */
    public long create(long tenantId, long userId, Map<String, Object> body, String idemKey) {
        JsonNode root = client.post()
                .uri("/api/v1/imagegen/generations")
                .headers(headers -> {
                    headers.set("X-User-Id", String.valueOf(userId));
                    headers.set("X-Tenant-Id", String.valueOf(tenantId));
                    headers.set("Idempotency-Key", idemKey);
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
        JsonNode data = data(root, "图像任务提交失败");
        long id = data.path("id").asLong(0);
        if (id <= 0) {
            throw new ImageGenException(data.path("errorMessage").asText("图像任务提交失败"));
        }
        return id;
    }

    /**
     * 查询任务。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param taskId   provider taskId
     * @return data
     */
    public JsonNode get(long tenantId, long userId, long taskId) {
        JsonNode root = client.get()
                .uri("/api/v1/imagegen/tasks/{id}", taskId)
                .headers(headers -> {
                    headers.set("X-User-Id", String.valueOf(userId));
                    headers.set("X-Tenant-Id", String.valueOf(tenantId));
                })
                .retrieve()
                .body(JsonNode.class);
        return data(root, "图像任务查询失败");
    }

    /**
     * 取消任务。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param taskId   provider taskId
     */
    public void cancel(long tenantId, long userId, long taskId) {
        client.post()
                .uri("/api/v1/imagegen/tasks/{id}/cancel", taskId)
                .headers(headers -> {
                    headers.set("X-User-Id", String.valueOf(userId));
                    headers.set("X-Tenant-Id", String.valueOf(tenantId));
                })
                .retrieve()
                .toBodilessEntity();
    }

    private JsonNode data(JsonNode root, String fallback) {
        if (root == null) {
            throw new ImageGenException(fallback);
        }
        if (root.path("code").asInt(0) != 0) {
            throw new ImageGenException(root.path("message").asText(fallback));
        }
        return root.path("data");
    }

    private static String trim(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    /** imagegen 调用异常。 */
    public static class ImageGenException extends RuntimeException {
        public ImageGenException(String message) {
            super(message);
        }
    }
}
