/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.app.port.PipelineCommandClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * 阶段命令 HTTP 客户端。
 *
 * <p>分层：infrastructure。所有调用透传租户，不直接操作数据库。</p>
 */
@Component
public class HttpPipelineCommandClient implements PipelineCommandClient {

    private final RestClient baseClient;
    private final RestClient datasetClient;
    private final RestClient trainingClient;
    private final RestClient artifactClient;
    private final RestClient servingClient;
    private final RestClient evalClient;
    private final ObjectMapper objectMapper;

    public HttpPipelineCommandClient(
            @Value("${maas.services.base-model-uri:http://localhost:8081}") String baseUri,
            @Value("${maas.services.dataset-uri:http://localhost:8082}") String datasetUri,
            @Value("${maas.services.training-uri:http://localhost:8083}") String trainingUri,
            @Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri,
            @Value("${maas.services.serving-uri:http://localhost:8085}") String servingUri,
            @Value("${maas.services.eval-uri:http://localhost:8086}") String evalUri,
            ObjectMapper objectMapper) {
        this.baseClient = RestClient.builder().baseUrl(baseUri).build();
        this.datasetClient = RestClient.builder().baseUrl(datasetUri).build();
        this.trainingClient = RestClient.builder().baseUrl(trainingUri).build();
        this.artifactClient = RestClient.builder().baseUrl(artifactUri).build();
        this.servingClient = RestClient.builder().baseUrl(servingUri).build();
        this.evalClient = RestClient.builder().baseUrl(evalUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public JsonNode pullBaseModel(Long id) {
        return post(baseClient, "/api/v1/base-models/" + id + "/pull", Map.of());
    }

    @Override
    public JsonNode pullTask(Long taskId) {
        return get(baseClient, "/api/v1/model-pull-tasks/" + taskId);
    }

    @Override
    public JsonNode importDataset(Long id) {
        return post(datasetClient, "/api/v1/datasets/" + id + "/import", Map.of());
    }

    @Override
    public JsonNode importTask(Long taskId) {
        return get(datasetClient, "/api/v1/dataset-imports/" + taskId);
    }

    @Override
    public JsonNode scanDataset(Long id) {
        return post(datasetClient, "/api/v1/datasets/" + id + "/asset-scan", Map.of());
    }

    @Override
    public JsonNode scanTask(Long taskId) {
        return get(datasetClient, "/api/v1/dataset-asset-scan-tasks/" + taskId);
    }

    @Override
    public JsonNode trainingByName(String name) {
        return get(trainingClient, "/api/v1/training-jobs/by-name?name=" + encode(name));
    }

    @Override
    public JsonNode createTraining(Map<String, Object> body) {
        return post(trainingClient, "/api/v1/training-jobs", body);
    }

    @Override
    public JsonNode trainingDetail(Long id) {
        return get(trainingClient, "/api/v1/training-jobs/" + id);
    }

    @Override
    public JsonNode retryTraining(Long id) {
        return post(trainingClient, "/api/v1/training-jobs/" + id + "/retry", Map.of());
    }

    @Override
    public JsonNode cancelTraining(Long id) {
        return post(trainingClient, "/api/v1/training-jobs/" + id + "/cancel", Map.of());
    }

    @Override
    public JsonNode artifactsBySourceJob(Long jobId) {
        return get(artifactClient, "/api/v1/artifacts?page=1&size=50&sourceJobId=" + jobId);
    }

    @Override
    public JsonNode inferenceByName(String name) {
        return get(servingClient, "/api/v1/inference-endpoints/by-name?name=" + encode(name));
    }

    @Override
    public JsonNode createInference(Map<String, Object> body) {
        return post(servingClient, "/api/v1/inference-endpoints", body);
    }

    @Override
    public JsonNode startInference(Long id) {
        return post(servingClient, "/api/v1/inference-endpoints/" + id + "/start", Map.of());
    }

    @Override
    public JsonNode inferenceDetail(Long id) {
        return get(servingClient, "/api/v1/inference-endpoints/" + id);
    }

    @Override
    public JsonNode releaseInference(Long id) {
        return post(servingClient, "/api/v1/inference-endpoints/" + id + "/release", Map.of());
    }

    @Override
    public JsonNode evalTaskByName(String name) {
        return get(evalClient, "/api/v1/eval-tasks?page=1&size=20&keyword=" + encode(name));
    }

    @Override
    public JsonNode createEvalTask(Map<String, Object> body) {
        return post(evalClient, "/api/v1/eval-tasks", body);
    }

    @Override
    public JsonNode evalTaskDetail(Long id) {
        return get(evalClient, "/api/v1/eval-tasks/" + id);
    }

    @Override
    public JsonNode inferenceStats(Long endpointId) {
        return get(servingClient, "/api/v1/inference-endpoints/" + endpointId + "/stats?window=1h");
    }

    private JsonNode get(RestClient client, String path) {
        try {
            String body = client.get().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            return data(body);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private JsonNode post(RestClient client, String path, Object payload) {
        try {
            String body = client.post().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve().body(String.class);
            return data(body);
        } catch (Exception ex) {  // noqa: BLE001
            throw new IllegalStateException("调用阶段服务失败 " + path + ": " + ex.getMessage(), ex);
        }
    }

    private JsonNode data(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root.has("code") && root.path("code").asInt() != 0) {
                throw new IllegalStateException(root.path("message").asText("阶段服务调用失败"));
            }
            if (!root.has("data")) {
                return null;
            }
            JsonNode data = root.path("data");
            return data.isNull() || data.isMissingNode() ? null : data;
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new IllegalStateException("阶段服务响应解析失败", ex);
        }
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }
}
