/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * 数据集派生（采样物化）客户端：训练开启物化时，异步触发 dataset-service 派生采样数据集。
 *
 * <p>分层：infrastructure。best-effort：失败仅告警，不阻断训练（C1 不等待）。</p>
 */
@Component
public class HttpDatasetTransformClient {

    private static final Logger log = LoggerFactory.getLogger(HttpDatasetTransformClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public HttpDatasetTransformClient(@Value("${maas.services.dataset-uri:http://localhost:8082}") String datasetUri,
                                      ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(datasetUri).build();
        this.objectMapper = objectMapper;
    }

    /** 触发采样物化派生（异步）。 */
    public void triggerSample(Long datasetId, String split, String mode, Double ratio, Long count, Integer seed) {
        if (datasetId == null) {
            return;
        }
        try {
            Map<String, Object> op = new java.util.LinkedHashMap<>();
            op.put("type", "sample");
            op.put("split", split);
            op.put("mode", mode == null ? "ratio" : mode);
            op.put("ratio", ratio == null ? 0.1 : ratio);
            op.put("count", count == null ? 0 : count);
            op.put("seed", seed == null ? 42 : seed);
            String body = objectMapper.writeValueAsString(Map.of("operations", List.of(op)));
            client.post().uri("/api/v1/datasets/{id}/transform", datasetId)
                    .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                    .header("Content-Type", "application/json")
                    .body(body)
                    .retrieve().body(String.class);
            log.info("[TRAIN MATERIALIZE] triggered sample transform datasetId={} split={}", datasetId, split);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[TRAIN MATERIALIZE] trigger failed datasetId={} split={}: {}", datasetId, split, ex.getMessage());
        }
    }
}
