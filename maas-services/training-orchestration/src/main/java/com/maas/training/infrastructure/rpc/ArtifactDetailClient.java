/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

/**
 * 制品详情读取客户端（读 storageUri 与 filesJson）。
 *
 * <p>分层：infrastructure。调用 artifact-service 详情接口，透传 {@code X-Tenant-Id}。</p>
 */
@Component
public class ArtifactDetailClient {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public ArtifactDetailClient(
            @Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(artifactUri).build();
        this.objectMapper = objectMapper;
    }

    /**
     * 读取制品存储地址与文件清单。
     *
     * @param artifactId 制品 ID
     * @return 制品引用；异常抛出交由调用方降级
     */
    public ArtifactRef fetch(long artifactId) {
        String response = client.get().uri("/api/v1/artifacts/{id}", artifactId)
                .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                .retrieve()
                .body(String.class);
        JsonNode data = parse(response).path("data");
        String storageUri = data.path("storageUri").asText(null);
        List<String> files = new ArrayList<>();
        String filesJson = data.path("filesJson").asText(null);
        if (filesJson != null && !filesJson.isBlank()) {
            JsonNode arr = parse(filesJson);
            if (arr.isArray()) {
                arr.forEach(node -> files.add(node.asText()));
            }
        }
        return new ArtifactRef(storageUri, files);
    }

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse artifact response: " + ex.getMessage(), ex);
        }
    }

    /**
     * 制品引用。
     *
     * @param storageUri 存储前缀
     * @param files      文件清单
     */
    public record ArtifactRef(String storageUri, List<String> files) {
    }
}
