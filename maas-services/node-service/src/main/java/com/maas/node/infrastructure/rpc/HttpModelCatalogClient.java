/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.node.app.port.ModelCatalog;
import com.maas.node.app.support.MemoryEstimator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 直连 base-model-service 内部接口的模型元数据客户端（GET /internal/base-models/{id}/meta）。
 *
 * <p>分层：infrastructure/rpc。透传 X-Tenant-Id；带超时；服务不可用/超时降级为明确错误（F1/F2）。</p>
 */
@Component
public class HttpModelCatalogClient implements ModelCatalog {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpModelCatalogClient(
            @Value("${maas.node.base-model-uri:http://model-service:8081}") String baseUri,
            @Value("${maas.node.base-model-connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${maas.node.base-model-read-timeout-ms:3000}") int readTimeoutMs,
            ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        this.client = RestClient.builder().baseUrl(baseUri).requestFactory(factory).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public MemoryEstimator.ModelMeta meta(long modelId, long tenantId) {
        String body;
        try {
            body = client.get()
                    .uri("/internal/base-models/{id}/meta", modelId)
                    .header("X-Tenant-Id", String.valueOf(tenantId))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
        } catch (ResourceAccessException ex) {  // 连接/读取超时
            throw new BizException(ErrorCode.INTERNAL_ERROR, "基座服务不可用或超时: " + ex.getMessage());
        } catch (RestClientException ex) {  // 4xx/5xx 等
            throw new BizException(ErrorCode.INTERNAL_ERROR, "基座服务调用失败: " + ex.getMessage());
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt(-1) != 0) {
                throw new BizException(ErrorCode.NOT_FOUND, "基座模型不存在: " + modelId);
            }
            JsonNode d = root.path("data");
            return new MemoryEstimator.ModelMeta(
                    longOrNull(d.path("parameterCount")),
                    intOrNull(d.path("contextLength")),
                    intOrNull(d.path("numLayers")),
                    intOrNull(d.path("numKvHeads")),
                    intOrNull(d.path("headDim")),
                    intOrNull(d.path("hiddenSize")),
                    textOrNull(d.path("quantFormat")),
                    textOrNull(d.path("weightFormat")),
                    longOrNull(d.path("sizeBytes")));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001 - 解析失败
            throw new BizException(ErrorCode.INTERNAL_ERROR, "模型元数据解析失败: " + modelId);
        }
    }

    private static Long longOrNull(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return null;
        }
        if (n.isNumber()) {
            return n.asLong();
        }
        String s = n.asText("");
        return s.isBlank() ? null : Long.parseLong(s);
    }

    private static Integer intOrNull(JsonNode n) {
        Long v = longOrNull(n);
        return v == null ? null : v.intValue();
    }

    private static String textOrNull(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return null;
        }
        String s = n.asText("");
        return s.isBlank() ? null : s;
    }
}
