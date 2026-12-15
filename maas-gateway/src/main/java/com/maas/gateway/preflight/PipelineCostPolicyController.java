/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.preflight;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流水线成本策略：平台级默认单价与分摊系数。
 *
 * <p>Runner 可被显式环境变量覆盖；未覆盖时使用本接口。</p>
 */
@RestController
@RequestMapping("/api/v1/pipeline/cost-policy")
public class PipelineCostPolicyController {

    private final double gpuHourlyCny;
    private final double tokenPer1kCny;
    private final double storageGbMonthCny;
    private final double evalCny;
    private final int retentionDays;
    private final double gpuShareFactor;
    private final double storageShareFactor;
    private final WebClient adminClient;

    public PipelineCostPolicyController(
            @Value("${maas.pipeline.cost.gpu-hourly-cny:0}") double gpuHourlyCny,
            @Value("${maas.pipeline.cost.token-per-1k-cny:0}") double tokenPer1kCny,
            @Value("${maas.pipeline.cost.storage-gb-month-cny:0}") double storageGbMonthCny,
            @Value("${maas.pipeline.cost.eval-cny:0}") double evalCny,
            @Value("${maas.pipeline.cost.storage-retention-days:30}") int retentionDays,
            @Value("${maas.pipeline.cost.gpu-share-factor:1}") double gpuShareFactor,
            @Value("${maas.pipeline.cost.storage-share-factor:1}") double storageShareFactor,
            @Value("${maas.gateway.auth.admin-uri:http://maas-admin-service:8090}") String adminUri) {
        this.gpuHourlyCny = gpuHourlyCny;
        this.tokenPer1kCny = tokenPer1kCny;
        this.storageGbMonthCny = storageGbMonthCny;
        this.evalCny = evalCny;
        this.retentionDays = Math.max(1, retentionDays);
        this.gpuShareFactor = gpuShareFactor;
        this.storageShareFactor = storageShareFactor;
        this.adminClient = WebClient.builder()
                .baseUrl(adminUri == null || adminUri.isBlank()
                        ? "http://maas-admin-service:8090" : adminUri)
                .build();
    }

    /** 查询平台默认成本策略（管理端设置优先，环境变量兜底）。 */
    @GetMapping
    public Mono<Map<String, Object>> get(ServerWebExchange exchange) {
        String tenant = exchange.getRequest().getHeaders().getFirst("X-Tenant-Id");
        long tenantId = tenant == null || tenant.isBlank() ? 0L : Long.parseLong(tenant);
        return adminClient.get()
                .uri("/internal/admin/settings/all?tenantId={tenantId}", tenantId)
                .retrieve().bodyToMono(JsonNode.class)
                .map(node -> node.path("data"))
                .onErrorResume(ex -> Mono.empty())
                .map(this::withSettings)
                .defaultIfEmpty(withSettings(null));
    }

    private Map<String, Object> withSettings(JsonNode data) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("currency", "CNY");
        out.put("gpuHourlyCny", number(data, "cost.gpu_hourly_cny", gpuHourlyCny));
        out.put("tokenPer1kCny", number(data, "cost.token_per_1k_cny", tokenPer1kCny));
        out.put("storageGbMonthCny", number(data, "cost.storage_gb_month_cny", storageGbMonthCny));
        out.put("evalCny", number(data, "cost.eval_cny", evalCny));
        out.put("storageRetentionDays", (int) number(data, "cost.storage_retention_days", retentionDays));
        out.put("gpuShareFactor", number(data, "cost.gpu_share_factor", gpuShareFactor));
        out.put("storageShareFactor", number(data, "cost.storage_share_factor", storageShareFactor));
        return out;
    }

    private static double number(JsonNode data, String key, double fallback) {
        if (data == null || !data.hasNonNull(key)) {
            return fallback;
        }
        try {
            return Double.parseDouble(data.path(key).asText());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
