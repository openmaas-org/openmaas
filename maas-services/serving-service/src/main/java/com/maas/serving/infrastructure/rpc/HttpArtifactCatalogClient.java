/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.domain.port.ArtifactCatalogClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 基于 HTTP 的制品目录客户端。
 *
 * <p>分层：infrastructure。调 artifact-service 详情接口读取存储地址。</p>
 */
@Component
public class HttpArtifactCatalogClient implements ArtifactCatalogClient {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpArtifactCatalogClient(@Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri,
                                     ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(artifactUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public ArtifactInfo requireArtifact(Long id) {
        try {
            String response = client.get().uri("/api/v1/artifacts/" + id)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.NOT_FOUND, "制品不可用: " + id);
            }
            JsonNode data = root.path("data");
            Long baseModelId = data.hasNonNull("baseModelId") ? data.path("baseModelId").asLong() : null;
            return new ArtifactInfo(id, data.path("name").asText(), data.path("status").asText(),
                    data.path("artifactType").asText(null), data.path("storageUri").asText(),
                    data.path("format").asText(null), baseModelId,
                    data.path("mode").asText(null), data.path("checksum").asText(null));
        } catch (BizException ex) {
            throw ex;
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "制品不存在: " + id);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "制品查询异常: " + ex.getMessage());
        }
    }
}
