/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.Map;

/** 评测任务查询客户端（EVALUATE 步骤轮询）。 */
@Component
public class HttpEvalTaskClient {

    private final RestClient client;
    private final RestClient servingClient;
    private final ObjectMapper objectMapper;

    public HttpEvalTaskClient(@Value("${maas.services.eval-uri:http://localhost:8086}") String evalUri,
                              @Value("${maas.services.serving-uri:http://localhost:8085}") String servingUri,
                              ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(evalUri).build();
        this.servingClient = RestClient.builder().baseUrl(servingUri).build();
        this.objectMapper = objectMapper;
    }

    /** 校验金标集存在。 */
    public void requireEvalSet(Long evalSetId) {
        checkExists(client, "/api/v1/eval-sets/" + evalSetId, "金标集不存在: " + evalSetId);
    }

    /** 校验推理实例存在且 running。 */
    public void requireRunningInference(Long inferenceInstanceId) {
        try {
            String body = servingClient.get().uri("/api/v1/inference-instances/" + inferenceInstanceId)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "推理实例不可用: " + root.path("message").asText());
            }
            String status = root.path("data").path("status").asText();
            if (!"running".equalsIgnoreCase(status)) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "推理实例不是 running 状态: " + status);
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "推理实例预检失败: " + ex.getMessage());
        }
    }

    private void checkExists(RestClient restClient, String path, String message) {
        try {
            String body = restClient.get().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        message + " (" + root.path("message").asText() + ")");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, message);
        }
    }

    /** 查询评测任务快照。 */
    public EvalTaskSnapshot detail(Long evalTaskId) {
        try {
            String body = client.get().uri("/api/v1/eval-tasks/" + evalTaskId)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "评测任务不可用: " + root.path("message").asText());
            }
            JsonNode data = root.path("data");
            return new EvalTaskSnapshot(data.path("id").asLong(),
                    data.path("artifactId").asLong(),
                    data.path("status").asText(),
                    data.path("score").isNumber() ? data.path("score").asDouble() : null,
                    data.path("gatePassed").isBoolean() ? data.path("gatePassed").asBoolean() : null,
                    data.path("metricsResultJson").asText(null));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "评测任务查询异常: " + ex.getMessage());
        }
    }

    /** 创建评测任务。 */
    public EvalTaskSnapshot create(Long artifactId, Long inferenceInstanceId, Long evalSetId,
                                   String method, Double threshold, String name) {
        try {
            Map<String, Object> body = new java.util.HashMap<>();
            body.put("name", name);
            body.put("artifactId", artifactId);
            body.put("inferenceInstanceId", inferenceInstanceId);
            body.put("evalSetId", evalSetId);
            body.put("evalType", "auto");
            body.put("method", method);
            body.put("threshold", threshold);
            String response = client.post().uri("/api/v1/eval-tasks")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body).retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "评测任务创建失败: " + root.path("message").asText());
            }
            JsonNode data = root.path("data");
            return new EvalTaskSnapshot(data.path("id").asLong(), data.path("artifactId").asLong(),
                    data.path("status").asText(),
                    data.path("score").isNumber() ? data.path("score").asDouble() : null,
                    data.path("gatePassed").isBoolean() ? data.path("gatePassed").asBoolean() : null,
                    data.path("metricsResultJson").asText(null));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "评测任务创建异常: " + ex.getMessage());
        }
    }

    /** 评测任务快照。 */
    public record EvalTaskSnapshot(Long id, Long artifactId, String status, Double score,
                                   Boolean gatePassed, String metricsJson) {
    }
}
