/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.minio.MinioProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 存储用量统计（M0 排障/仪表盘）。
 *
 * <p>分层：adapter/web。**不再遍历对象桶**（maas-models 对象多时耗时可 >15s，拖垮仪表盘）；
 * 改为读取对象存储（Silo，MinIO 兼容）Prometheus 指标（一次抓取，30s TTL 缓存），O(1) 返回用量与容量。</p>
 */
@Tag(name = "统计", description = "存储用量等聚合统计")
@RestController
@RequestMapping("/api/v1/stats")
@RequirePermission(module = "dataset", action = "read")
public class StatsController {

    private static final Logger log = LoggerFactory.getLogger(StatsController.class);

    /** 用量：集群已用字节。 */
    private static final String METRIC_USED = "minio_cluster_usage_total_bytes";
    /** 容量：可用/总字节。 */
    private static final String METRIC_FREE = "minio_cluster_capacity_usable_free_bytes";
    private static final String METRIC_TOTAL = "minio_cluster_capacity_usable_total_bytes";

    /** 指标抓取缓存 TTL（避免每次请求都抓对象存储指标）。 */
    private static final long CACHE_TTL_MS = 30_000L;

    private final String endpoint;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    private volatile Map<String, Long> cachedMetrics = Map.of();
    private volatile long cachedAt = 0L;

    public StatsController(MinioProperties properties) {
        this.endpoint = properties.getEndpoint();
    }

    /** 存储用量：集群已用字节与可用/总容量（来自 Silo/MinIO 兼容指标，30s 缓存）。 */
    @Operation(summary = "存储用量", description = "返回 usedBytes 与集群 freeBytes/totalBytes（读取 Silo/MinIO 兼容指标）")
    @GetMapping("/storage")
    public Result<Map<String, Object>> storage() {
        Map<String, Long> metrics = metricsCached();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("usedBytes", metrics.getOrDefault(METRIC_USED, 0L));
        result.put("buckets", List.of());
        Long freeBytes = metrics.get(METRIC_FREE);
        Long totalBytes = metrics.get(METRIC_TOTAL);
        if (freeBytes != null) {
            result.put("freeBytes", freeBytes);
        }
        if (totalBytes != null) {
            result.put("totalBytes", totalBytes);
        }
        return Result.ok(result);
    }

    /** 读取（带 TTL 缓存）Silo/MinIO 兼容集群指标：指标名 → 各样本求和。 */
    private Map<String, Long> metricsCached() {
        long now = System.currentTimeMillis();
        if (now - cachedAt < CACHE_TTL_MS && !cachedMetrics.isEmpty()) {
            return cachedMetrics;
        }
        synchronized (this) {
            now = System.currentTimeMillis();
            if (now - cachedAt < CACHE_TTL_MS && !cachedMetrics.isEmpty()) {
                return cachedMetrics;
            }
            Map<String, Long> parsed = scrapeMetrics();
            if (!parsed.isEmpty()) {
                cachedMetrics = parsed;
            }
            cachedAt = now;
            return cachedMetrics;
        }
    }

    /** 抓取并解析 Silo/MinIO 兼容集群指标（匿名；失败返回空表）。 */
    private Map<String, Long> scrapeMetrics() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint + "/minio/v2/metrics/cluster"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Map.of();
            }
            Map<String, Double> sums = new HashMap<>();
            for (String line : response.body().split("\n")) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                int sp = line.lastIndexOf(' ');
                if (sp <= 0) {
                    continue;
                }
                String name = line.substring(0, line.indexOf('{') > 0 ? line.indexOf('{') : sp).trim();
                try {
                    sums.merge(name, Double.parseDouble(line.substring(sp + 1).trim()), Double::sum);
                } catch (NumberFormatException ignored) {
                    // 跳过非数值样本
                }
            }
            Map<String, Long> result = new HashMap<>();
            sums.forEach((k, v) -> result.put(k, (long) (double) v));
            return result;
        } catch (Exception ex) {
            log.warn("[STATS] scrape minio metrics failed error={}", ex.getMessage());
            return Map.of();
        }
    }
}
