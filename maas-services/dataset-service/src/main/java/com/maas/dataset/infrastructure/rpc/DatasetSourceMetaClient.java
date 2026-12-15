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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 外部数据集源站元数据查询（HuggingFace / ModelScope）。
 *
 * <p>失败时返回 known=false，前端降级为手工/默认字段，不阻塞导入。</p>
 */
@Component
public class DatasetSourceMetaClient {

    /** 成功缓存 10 分钟。 */
    private static final long SUCCESS_TTL_MS = 10 * 60_000L;
    /** 失败短缓存 30 秒。 */
    private static final long FAILURE_TTL_MS = 30_000L;

    private final RestClient hf;
    private final RestClient ms;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    public DatasetSourceMetaClient(
            @Value("${maas.hf.endpoint:https://hf-mirror.com}") String hfEndpoint,
            @Value("${maas.modelscope.endpoint:https://modelscope.cn}") String msEndpoint,
            ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(8000);
        this.hf = RestClient.builder().baseUrl(hfEndpoint).requestFactory(factory).build();
        this.ms = RestClient.builder().baseUrl(msEndpoint).requestFactory(factory).build();
        this.objectMapper = objectMapper;
    }

    /**
     * 查询源站元数据。
     *
     * @param source hf/huggingface/modelscope
     * @param repoId 仓库 ID
     * @return 元数据；不可查询时 known=false
     */
    public SourceMeta query(String source, String repoId) {
        String normalized = source == null ? "" : source.toLowerCase();
        String key = normalized + "|" + repoId;
        long now = System.currentTimeMillis();
        Cached cached = cache.get(key);
        if (cached != null && now - cached.at < cached.ttlMs) {
            return cached.value;
        }
        SourceMeta meta = normalized.contains("modelscope") ? modelscope(repoId) : huggingface(repoId);
        cache.put(key, new Cached(meta, now, meta.known() ? SUCCESS_TTL_MS : FAILURE_TTL_MS));
        return meta;
    }

    /** 定期清理元数据缓存。 */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${maas.dataset.source-meta-clean-ms:300000}")
    public void cleanupCache() {
        long cutoff = System.currentTimeMillis() - 30 * 60_000L;
        cache.entrySet().removeIf(entry -> entry.getValue().at() < cutoff);
    }

    private SourceMeta huggingface(String repoId) {
        try {
            String body = hf.get().uri("/api/datasets/" + repoId + "?blobs=true")
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            JsonNode card = root.path("cardData");
            String displayName = text(card, "pretty_name", text(root, "id", repoId));
            String description = text(card, "description", "");
            List<String> languages = stringList(card.path("language"));
            if (languages.isEmpty()) {
                languages = tagged(root.path("tags"), "language:");
            }
            List<String> licenses = stringList(card.path("license"));
            if (licenses.isEmpty()) {
                licenses = tagged(root.path("tags"), "license:");
            }
            List<String> tags = stringList(card.path("tags"));
            if (tags.isEmpty()) {
                tags = stringList(root.path("tags"));
            }
            Set<String> formats = new LinkedHashSet<>();
            long totalBytes = 0;
            int fileCount = 0;
            JsonNode siblings = root.path("siblings");
            if (siblings.isArray()) {
                for (JsonNode file : siblings) {
                    String path = file.path("rfilename").asText("");
                    fileCount++;
                    totalBytes += Math.max(0, file.path("size").asLong(0));
                    String ext = extension(path);
                    if (isDataFormat(ext)) {
                        formats.add(ext);
                    }
                }
            }
            List<String> splits = new ArrayList<>();
            JsonNode infos = card.path("dataset_info");
            if (infos.isArray() && infos.size() > 0) {
                for (JsonNode split : infos.get(0).path("splits")) {
                    String name = split.path("name").asText("");
                    if (!name.isBlank()) splits.add(name);
                }
            }
            String modality = inferModality(root.path("tags"), formats);
            return new SourceMeta(repoId, true, displayName, description,
                    languages.isEmpty() ? "multi" : languages.get(0),
                    licenses.isEmpty() ? "" : licenses.get(0), tags,
                    modality, List.copyOf(formats), splits, fileCount, totalBytes);
        } catch (Exception ex) {
            return SourceMeta.unknown(repoId, ex.getMessage());
        }
    }

    private SourceMeta modelscope(String repoId) {
        try {
            String body = ms.get().uri("/api/v1/datasets/" + repoId).retrieve().body(String.class);
            JsonNode data = objectMapper.readTree(body).path("Data");
            String displayName = text(data, "ChineseName", text(data, "Name", repoId));
            String description = text(data, "Description", "");
            String license = text(data, "License", "");
            List<String> tags = new ArrayList<>();
            for (String tag : text(data, "UserDefineTags", "").split(",")) {
                if (!tag.isBlank()) tags.add(tag.trim());
            }
            return new SourceMeta(repoId, !data.isMissingNode(), displayName, description,
                    "multi", license, tags, "text", List.of(), List.of(), 0, 0);
        } catch (Exception ex) {
            return SourceMeta.unknown(repoId, ex.getMessage());
        }
    }

    private static String text(JsonNode node, String field, String fallback) {
        String value = node.path(field).asText("");
        return value.isBlank() ? fallback : value;
    }

    private static List<String> stringList(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                String value = item.asText("");
                if (!value.isBlank()) out.add(value);
            }
        } else if (node.isTextual() && !node.asText().isBlank()) {
            out.add(node.asText());
        }
        return out;
    }

    private static List<String> tagged(JsonNode tags, String prefix) {
        List<String> out = new ArrayList<>();
        for (String tag : stringList(tags)) {
            if (tag.startsWith(prefix)) out.add(tag.substring(prefix.length()));
        }
        return out;
    }

    private static boolean isDataFormat(String ext) {
        return java.util.Set.of("jsonl", "json", "csv", "tsv", "parquet", "arrow", "feather", "txt", "zip")
                .contains(ext);
    }

    private static String extension(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? "" : path.substring(dot + 1).toLowerCase();
    }

    private static String inferModality(JsonNode tags, Set<String> formats) {
        for (String tag : stringList(tags)) {
            if (tag.startsWith("modality:")) {
                return tag.substring("modality:".length());
            }
        }
        if (formats.contains("png") || formats.contains("jpg") || formats.contains("jpeg")
                || formats.contains("webp") || formats.contains("mp4") || formats.contains("wav")) {
            return "multimodal";
        }
        if (formats.contains("parquet") || formats.contains("csv")) {
            return "tabular";
        }
        return "text";
    }

    private record Cached(SourceMeta value, long at, long ttlMs) {
    }

    /**
     * 源站元数据。
     */
    public record SourceMeta(String repoId, boolean known, String displayName, String description,
                             String language, String license, List<String> tags, String modality,
                             List<String> formats, List<String> splits, int fileCount, long totalBytes) {
        /** 不可用结果。 */
        public static SourceMeta unknown(String repoId, String ignored) {
            return new SourceMeta(repoId, false, repoId, "", "multi", "", List.of(),
                    "text", List.of(), List.of(), 0, 0);
        }
    }
}
