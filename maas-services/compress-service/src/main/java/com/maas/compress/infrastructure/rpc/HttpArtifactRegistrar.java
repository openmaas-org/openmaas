/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.domain.port.ArtifactRegistrar;
import com.maas.compress.domain.vo.ArtifactRegistration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.Map;

/**
 * 基于 HTTP 的制品注册客户端。
 *
 * <p>分层：infrastructure。调用 artifact-service 的注册接口，透传 {@code X-Tenant-Id}。</p>
 */
@Component
public class HttpArtifactRegistrar implements ArtifactRegistrar {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpArtifactRegistrar(@Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri,
                                 ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(artifactUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public String promote(Long artifactId, String stage) {
        try {
            String response = client.post().uri("/api/v1/artifacts/" + artifactId + "/promote")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .body(Map.of("stage", stage))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt() != 0) {
                throw new IllegalStateException(root.path("message").asText());
            }
            return root.path("data").path("stage").asText(stage);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to promote artifact: " + ex.getMessage(), ex);
        }
    }

    @Override
    public void updateEvalSummary(Long artifactId, String evalSummaryJson) {
        try {
            String response = client.post().uri("/api/v1/artifacts/" + artifactId + "/eval-summary")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .body(Map.of("evalSummaryJson", evalSummaryJson))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt() != 0) {
                throw new IllegalStateException(root.path("message").asText());
            }
        } catch (Exception ex) {
            throw new IllegalStateException("failed to update eval summary: " + ex.getMessage(), ex);
        }
    }

    @Override
    public void updateModelCard(Long artifactId, String modelCardJson) {
        try {
            String response = client.put().uri("/api/v1/artifacts/" + artifactId + "/model-card")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .body(Map.of("modelCardJson", modelCardJson))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt() != 0) {
                throw new IllegalStateException(root.path("message").asText());
            }
        } catch (Exception ex) {
            throw new IllegalStateException("failed to update model card: " + ex.getMessage(), ex);
        }
    }

    @Override
    public Long register(ArtifactRegistration registration) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", registration.name());
        body.put("artifactType", registration.artifactType());
        body.put("sourceType", registration.sourceType());
        body.put("sourceJobId", registration.sourceJobId());
        body.put("baseModelId", registration.baseModelId());
        body.put("parentArtifactId", registration.parentArtifactId());
        body.put("storageUri", registration.storageUri());
        body.put("format", registration.format());
        body.put("sizeBytes", registration.sizeBytes());
        body.put("checksum", registration.checksum());
        body.put("metricsJson", registration.metricsJson());
        body.put("description", registration.description());
        try {
            String response = client.post().uri("/api/v1/artifacts")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .body(body)
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(response);
            return root.path("data").path("id").asLong();
        } catch (Exception ex) {
            throw new IllegalStateException("failed to register artifact: " + ex.getMessage(), ex);
        }
    }
}
