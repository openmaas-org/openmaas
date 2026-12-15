/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.minio.MinioTemplate;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.DatasetReleaseStatus;
import com.maas.dataset.domain.vo.DatasetStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 训练版本 split 解析。
 *
 * <p>训练版本必须 purpose=training、已发布，并在 manifest.splits.{split}.files
 * 下提供 data/{split}/ 内的文件。</p>
 */
@Tag(name = "训练版本 split", description = "按 manifest 解析训练版本 train/val/test 目录")
@RestController
@RequestMapping("/api/v1")
public class DatasetTrainingSplitController {

    private final DatasetRepository datasetRepository;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;

    public DatasetTrainingSplitController(DatasetRepository datasetRepository,
                                          MinioTemplate minioTemplate,
                                          ObjectMapper objectMapper) {
        this.datasetRepository = datasetRepository;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
    }

    /** 解析训练版本的指定 split。 */
    @Operation(summary = "解析训练版本 split")
    @GetMapping("/datasets/{id}/training-splits/{split}")
    public Result<Map<String, Object>> split(@PathVariable Long id, @PathVariable String split) {
        if (!split.matches("[a-zA-Z0-9_-]+")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法 split: " + split);
        }
        Dataset dataset = requireTrainingDataset(id);
        String base = versionBase(dataset.getStorageUri());
        JsonNode manifest = readManifest(base);
        return Result.ok(splitInfo(id, split, base, manifest));
    }

    /** 训练版本摘要：manifest 完整性、split rowCount、派生配方。 */
    @Operation(summary = "训练版本摘要")
    @GetMapping("/datasets/{id}/training-version-summary")
    public Result<Map<String, Object>> summary(@PathVariable Long id) {
        Dataset dataset = requireTrainingDataset(id);
        String base = versionBase(dataset.getStorageUri());
        JsonNode manifest = readManifest(base);
        String integrity = verifyManifestChecksum(manifest);
        Map<String, Object> splits = new LinkedHashMap<>();
        var fields = manifest.path("splits").fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            splits.put(entry.getKey(), splitInfo(id, entry.getKey(), base, manifest));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("datasetId", String.valueOf(id));
        out.put("name", dataset.getName());
        out.put("version", dataset.getVersion());
        out.put("manifestChecksum", manifest.path("manifestChecksum").asText(null));
        out.put("manifestChecksumAlgorithm", manifest.path("manifestChecksumAlgorithm").asText(null));
        out.put("integrity", integrity);
        out.put("splits", splits);
        out.put("leakage", leakage(manifest));
        out.put("rowLeakage", manifest.path("leakage"));
        out.put("recipe", recipe(dataset));
        return Result.ok(out);
    }

    /** 校验训练版本状态。 */
    private Dataset requireTrainingDataset(Long id) {
        Dataset dataset = datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在: " + id));
        if (dataset.getPurpose() != DatasetPurpose.TRAINING) {
            throw new BizException(ErrorCode.INVALID_PARAM, "数据集不是训练版本");
        }
        if (dataset.getStatus() != DatasetStatus.AVAILABLE
                || dataset.getReleaseStatus() != DatasetReleaseStatus.RELEASED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练版本必须 available + released");
        }
        return dataset;
    }

    /** 解析单个 split 并校验文件。 */
    private Map<String, Object> splitInfo(Long id, String split, String base, JsonNode manifest) {
        String integrity = verifyManifestChecksum(manifest);
        JsonNode splitNode = manifest.path("splits").path(split);
        if (!splitNode.isObject()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "manifest 缺少 split: " + split);
        }
        List<String> files = new ArrayList<>();
        String requiredPrefix = "data/" + split + "/";
        long rows = 0;
        boolean rowsComplete = true;
        for (JsonNode file : splitNode.path("files")) {
            String path = file.isTextual() ? file.asText() : file.path("path").asText("");
            if (!path.startsWith(requiredPrefix)) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "split 文件必须位于 " + requiredPrefix + ": " + path);
            }
            verifyFile(base, path, file);
            if (file.path("rowCount").isNumber()) {
                rows += file.path("rowCount").asLong();
            } else {
                rowsComplete = false;
            }
            files.add(path);
        }
        if (files.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "split 文件为空: " + split);
        }
        Long declaredRows = splitNode.path("rowCount").isNumber()
                ? splitNode.path("rowCount").asLong() : null;
        if (rowsComplete && declaredRows != null && rows != declaredRows) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "split rowCount 不一致: " + split + " manifest=" + declaredRows + " files=" + rows);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("datasetId", String.valueOf(id));
        out.put("split", split);
        out.put("uri", base + requiredPrefix);
        out.put("files", files);
        out.put("rowCount", declaredRows);
        out.put("checksum", manifest.path("manifestChecksum").asText(null));
        out.put("integrity", integrity);
        return out;
    }

    /** 跨 split 重复文件检测（sha256；文件级）。 */
    private List<Map<String, Object>> leakage(JsonNode manifest) {
        Map<String, List<String>> seen = new LinkedHashMap<>();
        var splitFields = manifest.path("splits").fields();
        while (splitFields.hasNext()) {
            var split = splitFields.next();
            for (JsonNode file : split.getValue().path("files")) {
                String sha = file.path("sha256").asText("");
                if (sha.isBlank()) {
                    continue;
                }
                String path = file.path("path").asText("");
                seen.computeIfAbsent(sha, k -> new ArrayList<>())
                        .add(split.getKey() + ":" + path);
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : seen.entrySet()) {
            java.util.Set<String> splits = new java.util.LinkedHashSet<>();
            for (String value : entry.getValue()) {
                splits.add(value.substring(0, value.indexOf(':')));
            }
            if (splits.size() > 1) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("sha256", entry.getKey());
                item.put("splits", splits);
                item.put("files", entry.getValue());
                out.add(item);
            }
        }
        return out;
    }

    /** 从 provenance.ops 提取派生配方摘要。 */
    private Map<String, Object> recipe(Dataset dataset) {
        Map<String, Object> out = new LinkedHashMap<>();
        String json = dataset.getProvenanceJson();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            JsonNode prov = objectMapper.readTree(json);
            out.put("sourceDatasetId", prov.path("derivedFromDatasetId").asText(null));
            out.put("sourceVersion", prov.path("derivedFromVersion").isNumber()
                    ? prov.path("derivedFromVersion").asInt() : null);
            String opsText = prov.path("ops").asText("");
            if (!opsText.isBlank()) {
                JsonNode ops = objectMapper.readTree(opsText);
                if (ops.isArray() && !ops.isEmpty()) {
                    JsonNode op = ops.get(0);
                    out.put("type", op.path("type").asText(null));
                    if (op.has("subsets")) {
                        out.put("subsetIds", op.path("subsets"));
                    }
                }
            }
        } catch (Exception ignored) {
            // provenance 不可解析时返回空配方
        }
        return out;
    }

    /** 数据前缀：storageUri 若指向文件，取父目录。 */
    private String versionBase(String storageUri) {
        if (storageUri == null || storageUri.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "数据集缺少 storageUri");
        }
        return storageUri.endsWith("/") ? storageUri
                : storageUri.substring(0, storageUri.lastIndexOf('/') + 1);
    }

    /** 校验 manifest 元数据摘要；旧 manifest 无算法时标记 legacy。 */
    private String verifyManifestChecksum(JsonNode manifest) {
        String algorithm = manifest.path("manifestChecksumAlgorithm").asText("");
        if (!"sha256-files-v1".equals(algorithm)) {
            return "legacy";
        }
        String expected = manifest.path("manifestChecksum").asText("");
        String actual = filesChecksum(manifest.path("files"));
        if (!actual.equals(expected)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "manifest checksum 不一致");
        }
        return "verified";
    }

    /** 文件元数据摘要：path/size/sha256/rowCount，按 path 排序。 */
    private String filesChecksum(JsonNode files) {
        List<String> rows = new ArrayList<>();
        for (JsonNode file : files) {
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
            return out.toString();
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INTERNAL_ERROR, "manifest checksum 计算失败");
        }
    }

    /** 文件存在性与大小校验。 */
    private void verifyFile(String base, String path, JsonNode file) {
        String[] parsed = MinioTemplate.parseUri(base + path);
        try {
            long actual = minioTemplate.stat(parsed[0], parsed[1]).size();
            if (file.path("size").isNumber() && actual != file.path("size").asLong()) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "文件大小不一致: " + path + " manifest=" + file.path("size").asLong()
                                + " actual=" + actual);
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "split 文件不存在: " + path);
        }
    }

    /** 读取版本 manifest。 */
    private JsonNode readManifest(String base) {
        String[] parsed = MinioTemplate.parseUri(base + "manifest.json");
        try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
            return objectMapper.readTree(in);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练版本缺少 manifest.json");
        }
    }
}
