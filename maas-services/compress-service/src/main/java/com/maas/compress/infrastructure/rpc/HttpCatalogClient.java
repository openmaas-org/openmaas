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
import com.maas.compress.domain.port.CatalogClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 基于 HTTP 的目录服务客户端。
 *
 * <p>分层：infrastructure。调用 artifact-service / base-model-service / dataset-service
 * 的详情接口解析引用，并透传 {@code X-Tenant-Id}。</p>
 */
@Component
public class HttpCatalogClient implements CatalogClient {

    private final RestClient artifactClient;
    private final RestClient baseModelClient;
    private final RestClient datasetClient;
    private final ObjectMapper objectMapper;

    public HttpCatalogClient(@Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri,
                             @Value("${maas.services.base-model-uri:http://localhost:8081}") String baseModelUri,
                             @Value("${maas.services.dataset-uri:http://localhost:8082}") String datasetUri,
                             ObjectMapper objectMapper) {
        this.artifactClient = RestClient.builder().baseUrl(artifactUri).build();
        this.baseModelClient = RestClient.builder().baseUrl(baseModelUri).build();
        this.datasetClient = RestClient.builder().baseUrl(datasetUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public CatalogItem requireBaseModel(Long id) {
        return fetch(baseModelClient, "/api/v1/base-models/" + id, "base_model", id);
    }

    @Override
    public CatalogItem requireArtifact(Long id) {
        return fetch(artifactClient, "/api/v1/artifacts/" + id, "artifact", id);
    }

    @Override
    public CatalogItem requireDataset(Long id) {
        return fetch(datasetClient, "/api/v1/datasets/" + id, "dataset", id);
    }

    /** 调用详情接口并解析统一响应体。 */
    private CatalogItem fetch(RestClient client, String path, String kind, Long id) {
        try {
            String body = client.get().uri(path)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        kind + " 不可用: " + root.path("message").asText());
            }
            JsonNode data = root.path("data");
            Long baseModelId = asLongOrNull(data.path("baseModelId"));
            Long sizeBytes = asLongOrNull(data.path("sizeBytes"));
            return new CatalogItem(kind, id, data.path("name").asText(),
                    data.path("status").asText(), extractStorageUri(data, kind),
                    baseModelId, sizeBytes, textOrNull(data.path("purpose")),
                    textOrNull(data.path("scanDisposition")));
        } catch (BizException ex) {
            throw ex;
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            HttpStatusCode status = ex.getStatusCode();
            if (status.value() == 404) {
                throw new BizException(ErrorCode.NOT_FOUND, kind + " 不存在: " + id);
            }
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, kind + " 查询失败: " + status.value());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, kind + " 查询异常: " + ex.getMessage());
        }
    }

    /** 文本字段；空串返回 null。 */
    private static String textOrNull(JsonNode node) {
        String value = node.asText(null);
        return value == null || value.isBlank() ? null : value;
    }

    /** 兼容 long-as-string 序列化：数字或文本数字均解析为 Long。 */
    private Long asLongOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asLong();
        }
        if (node.isTextual()) {
            try {
                return Long.parseLong(node.asText());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    /** 按类型取存储地址字段。 */
    private String extractStorageUri(JsonNode data, String kind) {
        return kind.equals("base_model")
                ? data.path("modelUri").asText(null)
                : data.path("storageUri").asText(null);
    }
}
