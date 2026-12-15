/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 平台成本策略客户端。
 *
 * <p>分层：infrastructure。优先读取管理端设置，失败回退本地默认。</p>
 */
@Component
public class PipelineCostPolicyClient {

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public PipelineCostPolicyClient(@Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri,
                                    ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
        this.objectMapper = objectMapper;
    }

    /** GPU 小时单价。 */
    public Double gpuHourlyCny(Long tenantId) {
        return number(tenantId, "cost.gpu_hourly_cny");
    }

    /** GPU 分摊系数。 */
    public Double gpuShareFactor(Long tenantId) {
        return number(tenantId, "cost.gpu_share_factor");
    }

    /** 每千 completion token 单价。 */
    public Double tokenPer1kCny(Long tenantId) {
        return number(tenantId, "cost.token_per_1k_cny");
    }

    /** 存储 GB/月单价。 */
    public Double storageGbMonthCny(Long tenantId) {
        return number(tenantId, "cost.storage_gb_month_cny");
    }

    /** 存储分摊系数。 */
    public Double storageShareFactor(Long tenantId) {
        return number(tenantId, "cost.storage_share_factor");
    }

    /** 租户预算（CNY）。 */
    public Double budgetCny(Long tenantId) {
        return number(tenantId, "cost.budget_cny");
    }

    /** 存储摊销天数。 */
    public Integer storageRetentionDays(Long tenantId) {
        Double value = number(tenantId, "cost.storage_retention_days");
        return value == null ? null : Math.max(1, value.intValue());
    }

    private Double number(Long tenantId, String key) {
        try {
            String body = client.get()
                    .uri("/internal/admin/settings/all?tenantId={tenantId}", tenantId == null ? 0 : tenantId)
                    .retrieve().body(String.class);
            if (body == null || body.isBlank()) {
                return null;
            }
            JsonNode data = objectMapper.readTree(body).path("data");
            if (!data.hasNonNull(key)) {
                return null;
            }
            return Double.parseDouble(data.path(key).asText());
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }
}
