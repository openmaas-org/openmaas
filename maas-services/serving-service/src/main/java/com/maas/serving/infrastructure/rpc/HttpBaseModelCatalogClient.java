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
import com.maas.serving.domain.port.BaseModelCatalogClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 基于 HTTP 的基模目录客户端。
 *
 * <p>分层：infrastructure。调 base-model-service 详情接口读取 modelUri。</p>
 */
@Component
public class HttpBaseModelCatalogClient implements BaseModelCatalogClient {

    private static final Logger log = LoggerFactory.getLogger(HttpBaseModelCatalogClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpBaseModelCatalogClient(@Value("${maas.services.base-model-uri:http://localhost:8081}") String baseModelUri,
                                      ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(baseModelUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public VariantInfo requireVariant(Long variantId) {
        try {
            String response = client.get().uri("/api/v1/model-asset-variants/" + variantId)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode data = objectMapper.readTree(response).path("data");
            boolean schedulable = data.path("schedulable").asBoolean(false);
            String status = data.path("status").asText();
            String downloadUri = data.path("downloadUri").asText();
            String entryDigest = data.path("entryDigest").asText();
            String storagePrefix = data.path("storagePrefix").asText();
            String parentModelName = data.path("parentModelName").asText();
            if (!schedulable) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "基模变体不可调度或缺少入口地址: " + variantId);
            }
            // 多文件 diffusers 目录没有单一入口权重；使用受控目录前缀作为 worker 输入，
            // 并用 variant ID 生成稳定 digest（缓存 key 同时包含 S3 manifest 摘要）。
            if (downloadUri.isBlank() || entryDigest.isBlank()) {
                if (storagePrefix.isBlank()) {
                    throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                            "基模变体缺少入口地址: " + variantId);
                }
                downloadUri = storagePrefix.endsWith("/")
                        ? storagePrefix : storagePrefix + "/";
                entryDigest = "sha256:variant-" + variantId;
                log.info("[BASE MODEL] directory variant fallback id={} uri={}",
                        variantId, downloadUri);
            }
            return new VariantInfo(variantId, data.path("baseModelId").asLong(), status,
                    downloadUri, entryDigest, true, parentModelName.isBlank() ? null : parentModelName);
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "基模变体不存在: " + variantId);
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "基模变体查询异常: " + ex.getMessage());
        }
    }

    @Override
    public java.util.Optional<BaseModelInfo> findBaseModelByName(String name) {
        if (name == null || name.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            String response = client.get().uri(uri -> uri.path("/api/v1/base-models")
                            .queryParam("keyword", name).queryParam("size", 100).build())
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode records = objectMapper.readTree(response).path("data").path("records");
            if (records.isArray()) {
                for (JsonNode item : records) {
                    if (name.equals(item.path("name").asText())) {
                        return java.util.Optional.of(new BaseModelInfo(
                                item.path("id").asLong(), item.path("status").asText(),
                                item.path("modelUri").asText(),
                                item.path("checksum").asText()));
                    }
                }
            }
        } catch (Exception ex) {  // noqa: BLE001 - 找不到时由上层给明确错误
            log.warn("[BASE MODEL] parent lookup failed name={}: {}", name, ex.getMessage());
        }
        return java.util.Optional.empty();
    }

    @Override
    public BaseModelInfo requireBaseModel(Long id) {
        try {
            String response = client.get().uri("/api/v1/base-models/" + id)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode data = objectMapper.readTree(response).path("data");
            JsonNode asset = data.path("assetSummary");
            if (!asset.isMissingNode() && !asset.isNull()
                    && asset.path("total").asLong(0) > 0
                    && asset.path("schedulable").asLong(0) == 0) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "基模无可调度变体（已被阻止/隔离或待人工确认）");
            }
            return new BaseModelInfo(id, data.path("status").asText(),
                    data.path("modelUri").asText(), data.path("checksum").asText());
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            throw new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在: " + id);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "基模查询异常: " + ex.getMessage());
        }
    }
}
