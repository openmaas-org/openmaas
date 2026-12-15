/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ModelScope 仓库体积估算与存在性校验（拉取前提示）。
 *
 * <p>分层：infrastructure。匿名调用 `GET /api/v1/models/{repo}/repo/files?Revision=..&Recursive=true`。
 * 外部调用较慢（connect 5s + read 8s），结果带 TTL 缓存以减少重复/并发请求。</p>
 */
@Component
public class MsEstimateClient {

    private static final int LARGE_FILE_LIMIT = 5;

    /** 成功结果缓存 10 分钟（体积基本不变）。 */
    private static final long SUCCESS_TTL_MS = 10 * 60_000L;
    /** 失败结果短缓存 30s，避免瞬时故障被长期缓存。 */
    private static final long FAILURE_TTL_MS = 30_000L;

    private final RestClient client;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    public MsEstimateClient(
            @Value("${maas.modelscope.endpoint:https://modelscope.cn}") String msEndpoint,
            ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(8000);
        this.client = RestClient.builder().baseUrl(msEndpoint).requestFactory(factory).build();
        this.objectMapper = objectMapper;
    }

    /**
     * 归一化版本：平台默认占位（空 / main / HEAD）映射为 ModelScope 默认分支 master。
     *
     * <p>ModelScope 默认分支为 master，直接透传 main 会 404。</p>
     *
     * @param revision 原始版本
     * @return 可用的 ModelScope 版本
     */
    private static String normalizeRevision(String revision) {
        if (revision == null || revision.isBlank()) {
            return "master";
        }
        String trimmed = revision.trim();
        if ("main".equalsIgnoreCase(trimmed) || "HEAD".equalsIgnoreCase(trimmed)) {
            return "master";
        }
        return trimmed;
    }

    /**
     * 估算 ModelScope 仓库体积；带 TTL 缓存。
     *
     * @param repoId   模型 ID
     * @param revision 版本，可空（默认 master）
     * @return 估算结果（Code!=200 或异常时 known=false）
     */
    public HfEstimateClient.Estimate estimate(String repoId, String revision) {
        String key = repoId + "|" + revision;
        long now = System.currentTimeMillis();
        Cached cached = cache.get(key);
        if (cached != null && now - cached.at < cached.ttlMs) {
            return cached.value;
        }
        HfEstimateClient.Estimate estimate = fetch(repoId, revision);
        cache.put(key, new Cached(estimate, now, estimate.known() ? SUCCESS_TTL_MS : FAILURE_TTL_MS));
        return estimate;
    }

    /** 定期清理过期估算缓存，避免搜索/仓库组合长期累积。 */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${maas.estimate.cache-clean-ms:300000}")
    public void cleanupCache() {
        long cutoff = System.currentTimeMillis() - 30 * 60_000L;
        cache.entrySet().removeIf(entry -> entry.getValue().at() < cutoff);
    }

    /** 实际请求 ModelScope 估算（无缓存）。 */
    private HfEstimateClient.Estimate fetch(String repoId, String revision) {
        try {
            String rev = normalizeRevision(revision);
            String body = client.get()
                    .uri("/api/v1/models/" + repoId + "/repo/files?Revision=" + rev
                            + "&Recursive=true")
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            if (root.path("Code").asInt(0) != 200) {
                return new HfEstimateClient.Estimate(repoId, revision, false, 0, 0, List.of());
            }
            JsonNode files = root.path("Data").path("Files");
            long total = 0;
            int count = 0;
            List<HfEstimateClient.FileSize> list = new ArrayList<>();
            if (files.isArray()) {
                for (JsonNode node : files) {
                    if (!"blob".equalsIgnoreCase(node.path("Type").asText("blob"))) {
                        continue;
                    }
                    long size = node.path("Size").asLong(-1);
                    if (size < 0) {
                        continue;
                    }
                    total += size;
                    count += 1;
                    list.add(new HfEstimateClient.FileSize(node.path("Path").asText(""), size));
                }
            }
            list.sort(Comparator.comparingLong(HfEstimateClient.FileSize::size).reversed());
            return new HfEstimateClient.Estimate(repoId, revision, true, count, total,
                    list.stream().limit(LARGE_FILE_LIMIT).toList());
        } catch (Exception ex) {
            return new HfEstimateClient.Estimate(repoId, revision, false, 0, 0, List.of());
        }
    }

    /** 缓存项。 */
    private record Cached(HfEstimateClient.Estimate value, long at, long ttlMs) {
    }
}
