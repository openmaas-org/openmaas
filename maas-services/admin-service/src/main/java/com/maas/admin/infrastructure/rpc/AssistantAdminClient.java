/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * assistant-service 内部调用客户端（携带目标租户头）。
 *
 * <p>分层：infrastructure/rpc。</p>
 */
@Component
public class AssistantAdminClient {

    private final RestClient client;

    public AssistantAdminClient(
            @Value("${maas.admin.assistant-uri:http://assistant-service:8089}") String uri) {
        this.client = RestClient.builder().baseUrl(uri)
                .defaultStatusHandler(org.springframework.http.HttpStatusCode::isError, (req, res) -> { })
                .build();
    }

    /** 查询某租户生效模型配置。 */
    public JsonNode modelConfig(long tenantId) {
        return client.get().uri("/api/v1/assistant/model-config")
                .header("X-Tenant-Id", String.valueOf(tenantId))
                .retrieve().body(JsonNode.class);
    }

    /** 保存某租户模型配置。 */
    public JsonNode updateModelConfig(long tenantId, JsonNode body) {
        return client.put().uri("/api/v1/assistant/model-config")
                .header("X-Tenant-Id", String.valueOf(tenantId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body).retrieve().body(JsonNode.class);
    }

    /** 连通性测试。 */
    public JsonNode test(long tenantId) {
        return client.post().uri("/internal/assistant/model-config/test")
                .header("X-Tenant-Id", String.valueOf(tenantId))
                .retrieve().body(JsonNode.class);
    }
}
