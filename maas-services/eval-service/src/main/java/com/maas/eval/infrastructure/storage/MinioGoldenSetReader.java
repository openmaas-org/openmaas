/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.storage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.minio.MinioTemplate;
import com.maas.eval.domain.port.GoldenSetReader;
import com.maas.eval.domain.vo.EvalSample;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 从 MinIO 读取金标集 JSONL。
 *
 * <p>分层：infrastructure。支持旧版单文件 URI，以及版本前缀下的
 * {@code manifest.json} 入口/多文件；不递归扫描目录。</p>
 */
@Component
public class MinioGoldenSetReader implements GoldenSetReader {

    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;

    public MinioGoldenSetReader(MinioTemplate minioTemplate, ObjectMapper objectMapper) {
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<EvalSample> read(String storageUri) {
        String[] parsed = MinioTemplate.parseUri(storageUri);
        String bucket = parsed[0];
        String key = parsed[1];
        List<EvalSample> samples = new ArrayList<>();
        try {
            if (storageUri.endsWith("/")) {
                readManifestFiles(bucket, key, samples);
            } else {
                readJsonl(bucket, key, samples);
            }
        } catch (Exception ex) {
            throw new IllegalStateException("failed to read golden set: " + storageUri, ex);
        }
        if (samples.isEmpty()) {
            throw new IllegalStateException("golden set is empty: " + storageUri);
        }
        return samples;
    }

    /** 读取版本前缀下的 manifest，并按入口或文件列表读取 JSONL。 */
    private void readManifestFiles(String bucket, String prefix, List<EvalSample> samples) throws Exception {
        JsonNode manifest;
        try (InputStream in = minioTemplate.getObject(bucket, prefix + "manifest.json")) {
            manifest = objectMapper.readTree(in);
        }
        verifyManifestChecksum(manifest);
        Map<String, JsonNode> entries = fileEntries(manifest.path("files"));
        String entrypoint = manifest.path("entrypoint").asText("");
        Set<String> files = new LinkedHashSet<>();
        if (!entrypoint.isBlank()) {
            files.add(entrypoint);
        } else {
            collectFiles(manifest.path("files"), files);
            collectFiles(manifest.path("splits").path("golden").path("files"), files);
        }
        if (files.isEmpty()) {
            throw new IllegalStateException("manifest has no entrypoint/files: " + prefix);
        }
        for (String file : files) {
            JsonNode entry = entries.get(file);
            verifyFile(bucket, prefix + file, entry);
            long rows = readJsonl(bucket, prefix + file, samples);
            if (entry != null && entry.path("rowCount").isNumber()
                    && rows != entry.path("rowCount").asLong()) {
                throw new IllegalStateException("golden manifest rowCount mismatch: " + file);
            }
        }
    }

    /** manifest 文件元数据校验和。 */
    private void verifyManifestChecksum(JsonNode manifest) {
        if (!"sha256-files-v1".equals(manifest.path("manifestChecksumAlgorithm").asText(""))) {
            return;
        }
        List<String> rows = new ArrayList<>();
        for (JsonNode file : manifest.path("files")) {
            rows.add(String.join("\t",
                    file.path("path").asText(""),
                    file.path("size").isNumber() ? file.path("size").asText() : "0",
                    file.path("sha256").asText(""),
                    file.path("rowCount").isNumber() ? file.path("rowCount").asText() : ""));
        }
        rows.sort(String::compareTo);
        String text = String.join("\n", rows) + "\n";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                out.append(String.format("%02x", b));
            }
            if (!out.toString().equals(manifest.path("manifestChecksum").asText(""))) {
                throw new IllegalStateException("golden manifest checksum mismatch");
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("golden manifest checksum failed", ex);
        }
    }

    /** path → manifest 文件条目。 */
    private Map<String, JsonNode> fileEntries(JsonNode values) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        if (values.isArray()) {
            for (JsonNode value : values) {
                if (value.isObject() && !value.path("path").asText("").isBlank()) {
                    out.put(value.path("path").asText(), value);
                }
            }
        }
        return out;
    }

    /** 文件存在性与大小校验（manifest 提供 size 时）。 */
    private void verifyFile(String bucket, String key, JsonNode entry) {
        if (entry == null || !entry.path("size").isNumber()) {
            return;
        }
        try {
            long actual = minioTemplate.stat(bucket, key).size();
            if (actual != entry.path("size").asLong()) {
                throw new IllegalStateException("golden file size mismatch: " + key);
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("golden file missing: " + key, ex);
        }
    }

    /** 从 manifest files 数组收集路径。 */
    private void collectFiles(JsonNode values, Set<String> files) {
        if (!values.isArray()) {
            return;
        }
        for (JsonNode value : values) {
            String path = value.isTextual() ? value.asText() : value.path("path").asText("");
            if (!path.isBlank()) {
                files.add(path);
            }
        }
    }

    /** 读取单个 JSONL 对象并追加样本，返回非空行数。 */
    private long readJsonl(String bucket, String key, List<EvalSample> samples) throws Exception {
        long rows = 0;
        try (InputStream in = minioTemplate.getObject(bucket, key);
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode node = objectMapper.readTree(line);
                samples.add(new EvalSample(node.path("input").asText(), node.path("expected").asText()));
                rows++;
            }
        }
        return rows;
    }
}
