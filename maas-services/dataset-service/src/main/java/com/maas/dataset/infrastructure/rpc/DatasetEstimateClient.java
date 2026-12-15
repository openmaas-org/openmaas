/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.rpc;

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
 * HuggingFace 数据集体积估算（导入前提示）。
 *
 * <p>分层：infrastructure。调用 HF 数据集 API `?blobs=true` 读取文件大小；失败时 known=false。
 * 外部调用较慢（connect 5s + read 8s），结果带 TTL 缓存以减少重复/并发请求。</p>
 */
@Component
public class DatasetEstimateClient {

    private static final int LARGE_FILE_LIMIT = 5;

    /** 成功结果缓存 10 分钟（体积基本不变）。 */
    private static final long SUCCESS_TTL_MS = 10 * 60_000L;
    /** 失败结果短缓存 30s，避免瞬时故障被长期缓存。 */
    private static final long FAILURE_TTL_MS = 30_000L;

    private final RestClient client;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    public DatasetEstimateClient(
            @Value("${maas.hf.endpoint:https://hf-mirror.com}") String hfEndpoint,
            ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(8000);
        this.client = RestClient.builder().baseUrl(hfEndpoint).requestFactory(factory).build();
        this.objectMapper = objectMapper;
    }

    /**
     * 估算数据集仓库体积（可按 subset/split 过滤）；带 TTL 缓存。
     *
     * @param repoId 仓库 ID
     * @param subset 子集名前缀，可空
     * @param split  拆分名，可空
     * @return 估算结果
     */
    public Estimate estimate(String repoId, String subset, String split) {
        String key = repoId + "|" + subset + "|" + split;
        long now = System.currentTimeMillis();
        Cached cached = cache.get(key);
        if (cached != null && now - cached.at < cached.ttlMs) {
            return cached.value;
        }
        Estimate estimate = fetch(repoId, subset, split);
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

    /** 实际请求 HF 估算（无缓存）。 */
    private Estimate fetch(String repoId, String subset, String split) {
        try {
            String body = client.get()
                    .uri("/api/datasets/" + repoId + "?blobs=true")
                    .retrieve().body(String.class);
            JsonNode siblings = objectMapper.readTree(body).path("siblings");
            long total = 0;
            int count = 0;
            List<FileSize> files = new ArrayList<>();
            if (siblings.isArray()) {
                for (JsonNode node : siblings) {
                    String path = node.path("rfilename").asText("");
                    long size = node.path("size").asLong(-1);
                    if (size < 0 || !matches(path, subset, split)) {
                        continue;
                    }
                    total += size;
                    count += 1;
                    files.add(new FileSize(path, size));
                }
            }
            files.sort(Comparator.comparingLong(FileSize::size).reversed());
            return new Estimate(repoId, true, count, total,
                    files.stream().limit(LARGE_FILE_LIMIT).toList());
        } catch (Exception ex) {
            return new Estimate(repoId, false, 0, 0, List.of());
        }
    }

    /** 缓存项。 */
    private record Cached(Estimate value, long at, long ttlMs) {
    }

    private boolean matches(String path, String subset, String split) {
        if (subset != null && !subset.isBlank() && !path.startsWith(subset + "/")) {
            return false;
        }
        if (split != null && !split.isBlank() && !path.contains("/" + split + "-") && !path.contains("/" + split + ".")) {
            return false;
        }
        return true;
    }

    /**
     * 估算结果。
     *
     * @param repoId     仓库 ID
     * @param known      是否获取成功
     * @param fileCount  文件数
     * @param totalBytes 总字节
     * @param largeFiles 较大文件
     */
    public record Estimate(String repoId, boolean known, int fileCount, long totalBytes,
                           List<FileSize> largeFiles) {
    }

    /**
     * 单文件大小。
     *
     * @param path 文件路径
     * @param size 字节
     */
    public record FileSize(String path, long size) {
    }
}
