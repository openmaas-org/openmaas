/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.minio.MinioTemplate;
import com.maas.image.domain.repository.ImageIndexRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 产物索引归档（M2-b）：将 manifest/SBOM/扫描报告写入对象存储 {@code images/{role}/{tag}/}，并落库检索。
 *
 * <p>分层：app。失败不阻断扫描（仅告警）。</p>
 */
@Service
public class ImageIndexArchiveService {

    private static final Logger log = LoggerFactory.getLogger(ImageIndexArchiveService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ImageIndexRepository indexRepository;
    private final MinioTemplate minio;
    private final String bucket;
    private final long maxInlineBytes;

    public ImageIndexArchiveService(ImageIndexRepository indexRepository,
                                    MinioTemplate minio,
                                    @Value("${maas.image.index.bucket:maas-images}") String bucket,
                                    @Value("${maas.image.index.max-inline-bytes:5242880}") long maxInlineBytes) {
        this.indexRepository = indexRepository;
        this.minio = minio;
        this.bucket = bucket == null || bucket.isBlank() ? "maas-images" : bucket;
        this.maxInlineBytes = maxInlineBytes <= 0 ? 5_242_880L : maxInlineBytes;
    }

    /** 归档产物（幂等；按 artifactId 覆盖索引）。 */
    public void archive(Long artifactId) {
        Map<String, Object> meta = indexRepository.artifactMeta(artifactId);
        if (meta == null) {
            log.warn("[IMAGE INDEX] artifact meta not found id={}", artifactId);
            return;
        }
        String labelsJson = str(meta.get("labelsjson"));
        String repository0 = str(meta.get("repository"));
        String tag0 = str(meta.get("tag"));
        String role = label(labelsJson, "maas.role", inferRole(repository0, tag0));
        String vendor = label(labelsJson, "maas.vendor", inferVendor(tag0));
        String tag = str(meta.get("tag"));
        String repository = str(meta.get("repository"));
        String digest = str(meta.get("digest"));
        String base = "images/" + role + "/" + tag + "/";
        String manifestKey = base + "manifest.json";
        String sbomKey = base + "sbom.cdx.json";
        String scanKey = base + "scan.json";
        String metaKey = base + "meta.json";
        try {
            minio.ensureBucket(bucket);
            put(manifestKey, manifestJson(repository, tag, digest, str(meta.get("platformsjson")), labelsJson,
                    str(meta.get("builtat"))));
            put(sbomKey, orEmpty(str(meta.get("sbomjson")), "{}"));
            put(scanKey, orEmpty(str(meta.get("scanjson")), "{}"));
            put(metaKey, metaJson(role, vendor, repository, tag, digest, str(meta.get("disposition")),
                    intOf(meta.get("critical")), intOf(meta.get("high")), intOf(meta.get("medium")),
                    intOf(meta.get("low")), manifestKey, sbomKey, scanKey));
        } catch (Exception ex) {  // noqa: BLE001 - 归档失败不阻断
            log.warn("[IMAGE INDEX] archive objects failed artifactId={}: {}", artifactId, ex.getMessage());
        }
        try {
            indexRepository.upsert(artifactId, 0L, role, vendor, repository, tag, digest,
                    str(meta.get("platformsjson")), longOf(meta.get("sizebytes")), manifestKey, sbomKey, scanKey,
                    metaKey, str(meta.get("disposition")), intOf(meta.get("critical")), intOf(meta.get("high")),
                    intOf(meta.get("medium")), intOf(meta.get("low")), offsetOf(meta.get("builtat")));
            log.info("[IMAGE INDEX] archived artifactId={} role={} tag={} key={}", artifactId, role, tag, base);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE INDEX] upsert row failed artifactId={}: {}", artifactId, ex.getMessage());
        }
    }

    private void put(String key, String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxInlineBytes) {
            log.warn("[IMAGE INDEX] object too large, skip key={} bytes={}", key, bytes.length);
            return;
        }
        String contentType = key.endsWith(".json") ? "application/json" : "application/octet-stream";
        minio.putObject(bucket, key, new ByteArrayInputStream(bytes), bytes.length, contentType);
    }

    private static String manifestJson(String repository, String tag, String digest, String platforms,
                                       String labels, String builtAt) throws Exception {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("schema", "maas.image.index/manifest-v1");
        n.put("repository", repository);
        n.put("tag", tag);
        n.put("digest", digest);
        n.put("builtAt", builtAt);
        n.set("platforms", parse(platforms));
        n.set("labels", parse(labels));
        return MAPPER.writeValueAsString(n);
    }

    private static String metaJson(String role, String vendor, String repository, String tag, String digest,
                                   String disposition, int c, int h, int m, int l, String manifestKey,
                                   String sbomKey, String scanKey) throws Exception {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("schema", "maas.image.index/meta-v1");
        n.put("role", role);
        n.put("vendor", vendor);
        n.put("repository", repository);
        n.put("tag", tag);
        n.put("digest", digest);
        n.put("disposition", disposition);
        n.put("critical", c);
        n.put("high", h);
        n.put("medium", m);
        n.put("low", l);
        n.put("manifestKey", manifestKey);
        n.put("sbomKey", sbomKey);
        n.put("scanKey", scanKey);
        return MAPPER.writeValueAsString(n);
    }

    private static JsonNode parse(String json) {
        try {
            return json == null || json.isBlank() ? MAPPER.createObjectNode() : MAPPER.readTree(json);
        } catch (Exception ex) {  // noqa: BLE001
            return MAPPER.createObjectNode();
        }
    }

    /** labels 缺失时按仓库/标签推断角色。 */
    private static String inferRole(String repository, String tag) {
        String s = ((repository == null ? "" : repository) + " " + (tag == null ? "" : tag)).toLowerCase();
        if (s.contains("trainer") || s.contains("train")) {
            return "train";
        }
        if (s.contains("compressor") || s.contains("quant")) {
            return "compress";
        }
        if (s.contains("inference") || s.contains("server") || s.contains("vllm") || s.contains("serving")) {
            return "infer";
        }
        if (s.contains("eval")) {
            return "eval";
        }
        return "unknown";
    }

    /** labels 缺失时按标签前缀推断厂商（cpu/amd/nvidia/huawei/intel）。 */
    private static String inferVendor(String tag) {
        if (tag == null || tag.isBlank()) {
            return "";
        }
        int dash = tag.indexOf('-');
        return dash > 0 ? tag.substring(0, dash) : "";
    }

    private static String label(String labelsJson, String key, String fallback) {
        try {
            JsonNode n = MAPPER.readTree(labelsJson == null ? "{}" : labelsJson);
            String v = n.path(key).asText("");
            return v.isBlank() ? fallback : v;
        } catch (Exception ex) {  // noqa: BLE001
            return fallback;
        }
    }

    private static String orEmpty(String v, String fallback) {
        return v == null || v.isBlank() ? fallback : v;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static int intOf(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private static Long longOf(Object o) {
        return o instanceof Number n ? n.longValue() : null;
    }

    private static OffsetDateTime offsetOf(Object o) {
        if (o instanceof OffsetDateTime t) {
            return t;
        }
        if (o instanceof java.sql.Timestamp ts) {
            return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        }
        return null;
    }
}
