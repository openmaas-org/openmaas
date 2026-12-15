/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.port.RegistryClient;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 本地仓库探测：可用性、包含平台、发布时间。 */
@Service
public class LocalRegistryProbe {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final RegistryClient registryClient;
    private final long ttlMs;
    private final int maxEntries;
    /** 探测缓存（key=repository@reference，TTL 内复用）。 */
    private final java.util.Map<String, Cached> cache = new java.util.concurrent.ConcurrentHashMap<>();

    public LocalRegistryProbe(RegistryClient registryClient,
                              @org.springframework.beans.factory.annotation.Value("${maas.image.registry.probe-ttl-ms:60000}")
                              long ttlMs,
                              @org.springframework.beans.factory.annotation.Value("${maas.image.registry.probe-cache-max:5000}")
                              int maxEntries) {
        this.registryClient = registryClient;
        this.ttlMs = ttlMs;
        this.maxEntries = Math.max(1, maxEntries);
    }

    /**
     * 探测本地仓库中镜像状态。
     *
     * @param repository 仓库
     * @param reference  digest 或 tag
     * @return 探测结果
     */
    public Result probe(String repository, String reference) {
        if (repository == null || repository.isBlank() || reference == null || reference.isBlank()) {
            return new Result(false, List.of(), null);
        }
        // 归一化：repository 可能带 tag（如 repo:tag），manifest 路径需去 tag
        String repo = com.maas.image.app.support.ImageRefs.repositoryOf(repository);
        if (ttlMs <= 0) {
            return doProbe(repo, reference);
        }
        String key = repo + "@" + reference;
        Cached hit = cache.get(key);
        if (hit != null && System.currentTimeMillis() - hit.at() < ttlMs) {
            return hit.result();
        }
        Result fresh = doProbe(repo, reference);
        cache.put(key, new Cached(fresh, System.currentTimeMillis()));
        evictOverflow();
        return fresh;
    }

    /** 超过容量上限时移除最旧条目，避免长时间运行无界增长。 */
    private void evictOverflow() {
        while (cache.size() > maxEntries) {
            java.util.Map.Entry<String, Cached> oldest = null;
            for (java.util.Map.Entry<String, Cached> entry : cache.entrySet()) {
                if (oldest == null || entry.getValue().at() < oldest.getValue().at()) {
                    oldest = entry;
                }
            }
            if (oldest == null) {
                return;
            }
            cache.remove(oldest.getKey(), oldest.getValue());
        }
    }

    /** 定期删除过期探测缓存，避免只读不清理导致内存累积。 */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${maas.image.registry.probe-clean-ms:300000}")
    public void cleanupCache() {
        long cutoff = System.currentTimeMillis() - Math.max(ttlMs * 10, 300_000L);
        cache.entrySet().removeIf(entry -> entry.getValue().at() < cutoff);
    }

    /** 实际探测（缓存未命中时）。 */
    private Result doProbe(String repository, String reference) {
        var manifest = registryClient.getManifest(repository, reference).orElse(null);
        if (manifest == null) {
            return new Result(false, List.of(), null);
        }
        try {
            JsonNode json = MAPPER.readTree(manifest.body());
            if (json.has("manifests")) {
                List<String> platforms = new ArrayList<>();
                for (JsonNode child : json.path("manifests")) {
                    JsonNode p = child.path("platform");
                    String os = p.path("os").asText("");
                    String arch = p.path("architecture").asText("");
                    if (os.isBlank() || arch.isBlank() || "unknown".equals(os) || "unknown".equals(arch)) {
                        continue;
                    }
                    String variant = p.hasNonNull("variant") ? p.path("variant").asText() : null;
                    platforms.add(variant == null ? os + "/" + arch : os + "/" + arch + "/" + variant);
                }
                return new Result(true, platforms, null);
            }
            JsonNode configRef = json.path("config");
            if (configRef.hasNonNull("digest")) {
                byte[] cfg = registryClient.getBlob(repository, configRef.path("digest").asText()).orElse(null);
                if (cfg != null) {
                    JsonNode c = MAPPER.readTree(cfg);
                    String os = c.path("os").asText("linux");
                    String arch = c.path("architecture").asText("amd64");
                    String variant = c.hasNonNull("variant") ? c.path("variant").asText() : null;
                    String platform = variant == null ? os + "/" + arch : os + "/" + arch + "/" + variant;
                    return new Result(true, List.of(platform), parseTime(c.path("created").asText(null)));
                }
            }
            return new Result(true, List.of(), null);
        } catch (Exception ex) {  // noqa: BLE001
            return new Result(false, List.of(), null);
        }
    }

    private OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /**
     * 探测结果。
     *
     * @param available   是否本地可用
     * @param platforms   包含平台
     * @param publishedAt 发布时间（可空）
     */
    public record Result(boolean available, List<String> platforms, OffsetDateTime publishedAt) {
    }

    /** 缓存条目。 */
    private record Cached(Result result, long at) {
    }
}
