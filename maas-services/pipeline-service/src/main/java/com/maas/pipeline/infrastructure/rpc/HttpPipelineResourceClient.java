/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.app.port.PipelineResourceClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 流水线资源读取 HTTP 客户端。
 *
 * <p>分层：infrastructure。透传租户头；读取失败返回 null，由预检转换为阻断/警告。</p>
 */
@Component
public class HttpPipelineResourceClient implements PipelineResourceClient {

    private final RestClient baseClient;
    private final RestClient datasetClient;
    private final RestClient artifactClient;
    private final RestClient trainingClient;
    private final RestClient servingClient;
    private final RestClient nodeClient;
    private final RestClient evalClient;
    private final RestClient schedulerClient;
    private final ObjectMapper objectMapper;

    public HttpPipelineResourceClient(
            @Value("${maas.services.base-model-uri:http://localhost:8081}") String baseUri,
            @Value("${maas.services.dataset-uri:http://localhost:8082}") String datasetUri,
            @Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri,
            @Value("${maas.services.training-uri:http://localhost:8083}") String trainingUri,
            @Value("${maas.services.serving-uri:http://localhost:8085}") String servingUri,
            @Value("${maas.services.node-uri:http://localhost:8091}") String nodeUri,
            @Value("${maas.services.eval-uri:http://localhost:8086}") String evalUri,
            @Value("${maas.services.scheduler-uri:http://localhost:8088}") String schedulerUri,
            ObjectMapper objectMapper) {
        this.baseClient = RestClient.builder().baseUrl(baseUri).build();
        this.datasetClient = RestClient.builder().baseUrl(datasetUri).build();
        this.artifactClient = RestClient.builder().baseUrl(artifactUri).build();
        this.trainingClient = RestClient.builder().baseUrl(trainingUri).build();
        this.servingClient = RestClient.builder().baseUrl(servingUri).build();
        this.nodeClient = RestClient.builder().baseUrl(nodeUri).build();
        this.evalClient = RestClient.builder().baseUrl(evalUri).build();
        this.schedulerClient = RestClient.builder().baseUrl(schedulerUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public JsonNode baseModel(Long id) {
        return get(baseClient, "/api/v1/base-models/" + id);
    }

    @Override
    public JsonNode dataset(Long id) {
        return get(datasetClient, "/api/v1/datasets/" + id);
    }

    @Override
    public JsonNode artifact(Long id) {
        return get(artifactClient, "/api/v1/artifacts/" + id);
    }

    @Override
    public JsonNode trainingRuntimeNodes() {
        return get(trainingClient, "/api/v1/training-runtime/nodes");
    }

    @Override
    public JsonNode servingRuntimeNodes() {
        return get(servingClient, "/api/v1/serving-runtime/nodes");
    }

    @Override
    public JsonNode inferenceCapabilities() {
        return get(servingClient, "/api/v1/inference-capabilities");
    }

    @Override
    public JsonNode resolveTrainingImage(String method, String trainerId, String nodeId, String arch) {
        try {
            String body = trainingClient.post().uri("/api/v1/training-jobs/resolve-image")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(java.util.Map.of(
                            "method", method == null ? "" : method,
                            "trainerId", trainerId == null ? "" : trainerId,
                            "nodeId", nodeId == null ? "" : nodeId,
                            "arch", arch == null ? "" : arch))
                    .retrieve().body(String.class);
            return data(body);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    @Override
    public JsonNode trainingJob(Long id) {
        return get(trainingClient, "/api/v1/training-jobs/" + id);
    }

    @Override
    public JsonNode inferenceEndpoint(Long id) {
        return get(servingClient, "/api/v1/inference-endpoints/" + id);
    }

    @Override
    public JsonNode evalTask(Long id) {
        return get(evalClient, "/api/v1/eval-tasks/" + id);
    }

    @Override
    public JsonNode node(String nodeId) {
        return get(nodeClient, "/api/v1/nodes/" + URLEncoder.encode(nodeId, StandardCharsets.UTF_8));
    }

    @Override
    public JsonNode nodes() {
        return get(nodeClient, "/api/v1/nodes?page=1&size=100");
    }

    @Override
    public JsonNode gpuLatest() {
        return get(schedulerClient, "/api/v1/gpus/latest");
    }

    @Override
    public JsonNode gpuUsage() {
        return get(schedulerClient, "/api/v1/gpu-usage");
    }

    @Override
    public JsonNode gpuAllocations() {
        return get(schedulerClient, "/api/v1/gpu-allocations?page=1&size=200");
    }

    private JsonNode data(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root.has("code") && root.path("code").asInt() != 0) {
                return null;
            }
            JsonNode value = root.path("data");
            return value.isNull() || value.isMissingNode() ? null : value;
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private JsonNode get(RestClient client, String path) {
        try {
            String body = client.get().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            if (body == null || body.isBlank()) {
                return null;
            }
            JsonNode root = objectMapper.readTree(body);
            if (root.has("code") && root.path("code").asInt() != 0) {
                return null;
            }
            if (!root.has("data")) {
                return null;
            }
            JsonNode data = root.path("data");
            return data.isNull() || data.isMissingNode() ? null : data;
        } catch (Exception ex) {  // noqa: BLE001 - 预检失败转为检查项
            return null;
        }
    }
}
