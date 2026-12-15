/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.training.domain.port.CatalogClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 基于 HTTP 的目录服务客户端。
 *
 * <p>分层：infrastructure。调用 base-model-service / dataset-service 的详情接口校验引用，
 * 并透传 {@code X-Tenant-Id}。</p>
 */
@Component
public class HttpCatalogClient implements CatalogClient {

    private final RestClient baseModelClient;
    private final RestClient datasetClient;
    private final ObjectMapper objectMapper;

    public HttpCatalogClient(@Value("${maas.services.base-model-uri:http://localhost:8081}") String baseModelUri,
                             @Value("${maas.services.dataset-uri:http://localhost:8082}") String datasetUri,
                             ObjectMapper objectMapper) {
        this.baseModelClient = RestClient.builder().baseUrl(baseModelUri).build();
        this.datasetClient = RestClient.builder().baseUrl(datasetUri).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public CatalogItem requireBaseModel(Long id) {
        return fetch(baseModelClient, "/api/v1/base-models/" + id, "base_model", id);
    }

    @Override
    public CatalogItem requireDataset(Long id) {
        CatalogItem item = fetch(datasetClient, "/api/v1/datasets/" + id, "dataset", id);
        assertDatasetSchedulable(id);
        return item;
    }

    @Override
    public CatalogItem requireDatasetSubset(Long datasetId, Long subsetId) {
        if (datasetId == null || subsetId == null) {
            return null;
        }
        try {
            String body = datasetClient.get()
                    .uri("/api/v1/datasets/" + datasetId + "/subsets")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                        "子集查询失败: " + root.path("message").asText());
            }
            for (JsonNode s : root.path("data")) {
                if (s.path("id").asLong() == subsetId) {
                    return new CatalogItem("subset", subsetId, s.path("name").asText(),
                            s.path("status").asText(""), s.path("materializedUri").asText(null));
                }
            }
            return null;
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE, "子集查询异常: " + ex.getMessage());
        }
    }

    @Override
    public TrainingSplit requireTrainingSplit(Long trainingVersionId, String split) {
        try {
            String body = datasetClient.get()
                    .uri("/api/v1/datasets/" + trainingVersionId + "/training-splits/"
                            + java.net.URLEncoder.encode(split, java.nio.charset.StandardCharsets.UTF_8))
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                        "训练 split 解析失败: " + root.path("message").asText());
            }
            JsonNode data = root.path("data");
            return new TrainingSplit(data.path("uri").asText(null),
                    data.path("rowCount").isNumber() ? data.path("rowCount").asLong() : null,
                    data.path("checksum").asText(null));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                    "训练 split 查询异常: " + ex.getMessage());
        }
    }

    @Override
    public TrainingLeakage requireTrainingLeakage(Long trainingVersionId) {
        try {
            String body = datasetClient.get()
                    .uri("/api/v1/datasets/" + trainingVersionId + "/training-version-summary")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                        "训练版本摘要查询失败: " + root.path("message").asText());
            }
            JsonNode data = root.path("data");
            long files = data.path("leakage").isArray() ? data.path("leakage").size() : 0;
            long rows = data.path("rowLeakage").path("rowCount").asLong(0);
            return new TrainingLeakage(files, rows);
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.TRAINING_DATASET_UNAVAILABLE,
                    "训练版本摘要查询异常: " + ex.getMessage());
        }
    }

    @Override
    public CatalogItem requireVariant(Long baseModelId, String variant) {        if (variant == null || variant.isBlank()) {
            return null;
        }
        try {
            String body = baseModelClient.get()
                    .uri("/api/v1/base-models/" + baseModelId + "/variants")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("code").asInt() != 0) {
                throw new BizException(ErrorCode.TRAINING_VARIANT_UNSCHEDULABLE,
                        "变体查询失败: " + root.path("message").asText());
            }
            JsonNode target = null;
            for (JsonNode v : root.path("data")) {
                String key = v.path("variant").asText(null);
                String normalized = v.path("normalizedId").asText(null);
                if (variant.equals(key) || variant.equals(normalized)) {
                    target = v;
                    break;
                }
            }
            if (target == null) {
                throw new BizException(ErrorCode.TRAINING_VARIANT_UNSCHEDULABLE, "变体不存在: " + variant);
            }
            if (!target.path("schedulable").asBoolean(false)) {
                throw new BizException(ErrorCode.TRAINING_VARIANT_UNSCHEDULABLE,
                        "变体不可调度（role/disposition/status 限制）: " + variant);
            }
            return new CatalogItem("variant", baseModelId, variant,
                    target.path("status").asText(""), target.path("storagePrefix").asText(null));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.TRAINING_VARIANT_UNSCHEDULABLE,
                    "变体查询异常: " + ex.getMessage());
        }
    }

    /** 数据集收尾扫描调度判定：已扫描且不可调度（blocked/quarantined）则拒绝引用。 */
    private void assertDatasetSchedulable(Long id) {
        try {
            String body = datasetClient.get()
                    .uri("/api/v1/internal/datasets/" + id + "/scan-decision")
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .retrieve().body(String.class);
            JsonNode data = objectMapper.readTree(body).path("data");
            boolean scanned = data.path("scanned").asBoolean(false);
            boolean schedulable = data.path("schedulable").asBoolean(true);
            if (scanned && !schedulable) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "数据集未通过收尾扫描（已被阻止/隔离），不可调度");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001 - 决策接口不可用时放行，避免误锁
            // ignore
        }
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
            if (kind.equals("base_model")) {
                JsonNode asset = data.path("assetSummary");
                if (!asset.isMissingNode() && !asset.isNull()
                        && asset.path("total").asLong(0) > 0
                        && asset.path("schedulable").asLong(0) == 0) {
                    throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                            "基模无可调度变体（已被阻止/隔离或待人工确认）");
                }
            }
            String storageUri = kind.equals("base_model")
                    ? data.path("modelUri").asText(null)
                    : data.path("storageUri").asText(null);
            String modality = data.path("modality").isMissingNode() ? null : data.path("modality").asText(null);
            String taskType = data.path("taskType").isMissingNode() ? null : data.path("taskType").asText(null);
            return new CatalogItem(kind, id, data.path("name").asText(), data.path("status").asText(),
                    storageUri, modality, taskType);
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
}
