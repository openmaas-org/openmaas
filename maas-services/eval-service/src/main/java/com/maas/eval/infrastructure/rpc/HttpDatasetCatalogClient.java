/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.eval.domain.port.DatasetCatalogClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 基于 HTTP 的数据集目录客户端（调 dataset-service）。
 *
 * <p>分层：infrastructure。金标集绑定 dataset_id 时，存储地址与校验和以平台数据集为准，
 * 避免绕过平台直接使用后台路径。</p>
 */
@Component
public class HttpDatasetCatalogClient implements DatasetCatalogClient {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpDatasetCatalogClient(
            @Value("${maas.services.dataset-uri:http://localhost:8082}") String datasetUri,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(datasetUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public DatasetItem require(Long id) {
        try {
            String body = client.get().uri("/api/v1/datasets/" + id)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "数据集不可用: " + root.path("message").asText());
            }
            JsonNode data = root.path("data");
            return new DatasetItem(id, data.path("name").asText(null),
                    data.path("status").asText(null), data.path("storageUri").asText(null),
                    data.path("checksum").asText(null), data.path("purpose").asText(null),
                    data.path("scanDisposition").asText(null));
        } catch (BizException ex) {
            throw ex;
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在: " + id);
            }
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "数据集查询失败: " + ex.getStatusCode().value());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "数据集查询异常: " + ex.getMessage());
        }
    }
}
