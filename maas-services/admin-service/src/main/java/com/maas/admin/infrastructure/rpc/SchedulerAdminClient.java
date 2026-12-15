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
 * scheduler-service 内部调用客户端（携带目标租户头）。
 *
 * <p>分层：infrastructure/rpc。</p>
 */
@Component
public class SchedulerAdminClient {

    private final RestClient client;

    public SchedulerAdminClient(
            @Value("${maas.admin.scheduler-uri:http://scheduler-service:8088}") String uri) {
        this.client = RestClient.builder().baseUrl(uri)
                .defaultStatusHandler(org.springframework.http.HttpStatusCode::isError, (req, res) -> { })
                .build();
    }

    /** 全部策略。 */
    public JsonNode listPolicies(long tenantId) {
        return client.get().uri("/api/v1/gpu-policies")
                .header("X-Tenant-Id", String.valueOf(tenantId))
                .retrieve().body(JsonNode.class);
    }

    /** 生效策略。 */
    public JsonNode effectivePolicy(long tenantId, String scope, String scopeKey) {
        return client.get().uri(builder -> {
            builder.path("/api/v1/gpu-policies/{scope}");
            if (scopeKey != null && !scopeKey.isBlank()) {
                builder.queryParam("scopeKey", scopeKey);
            }
            return builder.build(scope);
        }).header("X-Tenant-Id", String.valueOf(tenantId))
                .retrieve().body(JsonNode.class);
    }

    /** upsert 策略。 */
    public JsonNode upsertPolicy(long tenantId, String scope, JsonNode body) {
        return client.put().uri("/api/v1/gpu-policies/{scope}", scope)
                .header("X-Tenant-Id", String.valueOf(tenantId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body).retrieve().body(JsonNode.class);
    }
}
