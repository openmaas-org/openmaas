/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.minio.MinioProperties;
import com.maas.common.minio.MinioTemplate;
import com.maas.dataset.app.support.DatasetPaths;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.port.DatasetFileStorage;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.StoredObject;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据集浏览器直传（预签名 / 分片）：后端只签发 URL 与注册元数据，文件流不经过服务端。
 *
 * <p>分层：app。对象键受数据集前缀约束，防越权写。小文件整对象 PUT，大文件分片 + 断点续传。</p>
 */
@Service
public class DatasetDirectUploadService {

    private static final Logger log = LoggerFactory.getLogger(DatasetDirectUploadService.class);

    private final DatasetRepository datasetRepository;
    private final DatasetFileStorage fileStorage;
    private final MinioTemplate minioTemplate;
    private final MinioProperties minioProperties;
    private final ObjectMapper objectMapper;
    private final String datasetPrefix;
    private final long partSize;
    private final long singleThreshold;
    private final long presignExpiry;

    public DatasetDirectUploadService(DatasetRepository datasetRepository,
                                      DatasetFileStorage fileStorage,
                                      MinioTemplate minioTemplate,
                                      MinioProperties minioProperties,
                                      ObjectMapper objectMapper,
                                      @Value("${maas.storage.dataset-prefix:datasets}") String datasetPrefix,
                                      @Value("${maas.upload.part-size:16777216}") long partSize,
                                      @Value("${maas.upload.single-threshold:16777216}") long singleThreshold,
                                      @Value("${maas.upload.presign-expiry-seconds:3600}") long presignExpiry) {
        this.datasetRepository = datasetRepository;
        this.fileStorage = fileStorage;
        this.minioTemplate = minioTemplate;
        this.minioProperties = minioProperties;
        this.objectMapper = objectMapper;
        this.datasetPrefix = datasetPrefix;
        this.partSize = Math.max(5 * 1024 * 1024, partSize);
        this.singleThreshold = Math.max(1, singleThreshold);
        this.presignExpiry = Math.max(60, presignExpiry);
    }

    /** 直传初始化结果。 */
    public record InitResult(String key, String mode, String uploadUrl, String uploadId,
                            long partSize, int partCount) {
    }

    /**
     * 初始化直传：小文件返回整对象预签名 URL；大文件开启分片并返回 uploadId。
     *
     * @param datasetId 数据集 ID
     * @param path      相对路径（可含子目录）
     * @param size      文件字节数
     * @return 初始化结果
     */
    public InitResult init(Long datasetId, String path, long size, String publicEndpoint) {
        Dataset dataset = requireDataset(datasetId);
        String key = buildKey(dataset, path);
        String[] parsed = MinioTemplate.parseUri("s3://" + bucket() + "/" + key);
        if (size > 0 && size < singleThreshold) {
            String url = minioTemplate.presignPutPublic(parsed[0], parsed[1], presignExpiry,
                    publicEndpoint);
            return new InitResult(key, "put", url, null, 0, 0);
        }
        int partCount = size > 0 ? (int) ((size + partSize - 1) / partSize) : 1;
        String uploadId = minioTemplate.createMultipart(parsed[0], parsed[1]);
        log.debug("[SERVICE] directUploadInit datasetId={} key={} size={} parts={}",
                datasetId, key, size, partCount);
        return new InitResult(key, "multipart", null, uploadId, partSize, partCount);
    }

    /** 某分片预签名 URL。 */
    public String presignPart(Long datasetId, String key, String uploadId, int partNumber,
                               String publicEndpoint) {
        assertKeyOwned(datasetId, key);
        String[] parsed = MinioTemplate.parseUri("s3://" + bucket() + "/" + key);
        return minioTemplate.presignPartPublic(parsed[0], parsed[1], uploadId, partNumber,
                presignExpiry, publicEndpoint);
    }

    /** 完成分片上传。 */
    public void complete(Long datasetId, String key, String uploadId,
                         Map<Integer, String> parts) {
        assertKeyOwned(datasetId, key);
        String[] parsed = MinioTemplate.parseUri("s3://" + bucket() + "/" + key);
        minioTemplate.completeMultipart(parsed[0], parsed[1], uploadId, parts);
        log.debug("[SERVICE] directUploadComplete datasetId={} key={} parts={}",
                datasetId, key, parts.size());
    }

    /** 中止分片上传。 */
    public void abort(Long datasetId, String key, String uploadId) {
        assertKeyOwned(datasetId, key);
        String[] parsed = MinioTemplate.parseUri("s3://" + bucket() + "/" + key);
        minioTemplate.abortMultipart(parsed[0], parsed[1], uploadId);
    }

    /**
     * 全部文件传完后收尾：写清单、回写大小/校验和并置为可用。
     *
     * @param datasetId 数据集 ID
     * @param entries   相对路径与大小列表
     * @return 更新后的数据集
     */
    @Transactional
    public Dataset finalizeUpload(Long datasetId, List<Map<String, Object>> entries) {
        Dataset dataset = requireDataset(datasetId);
        String prefix = prefixOf(dataset);
        String bucket = bucket();
        // 合并既有清单（追加上传：同路径覆盖）
        Map<String, Map<String, Object>> merged = new LinkedHashMap<>();
        readExistingManifest(bucket, prefix, merged);
        List<String> missing = new ArrayList<>();
        for (Map<String, Object> entry : entries) {
            String rel = sanitizeRel(String.valueOf(entry.get("path")));
            long size = entry.get("size") instanceof Number number ? number.longValue() : 0L;
            try {
                io.minio.StatObjectResponse stat = minioTemplate.stat(bucket, prefix + rel);
                if (stat.size() != size) {
                    missing.add(rel + "(size " + stat.size() + "!=" + size + ")");
                    continue;
                }
            } catch (Exception ex) {
                missing.add(rel + "(missing)");
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("path", rel);
            item.put("size", size);
            item.put("objectKey", prefix + rel);
            Object sha = entry.get("sha256");
            if (sha instanceof String value && !value.isBlank()) {
                item.put("sha256", value);
            }
            merged.put(rel, item);
        }
        if (!missing.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "直传收尾校验失败（对象缺失或大小不一致）: " + String.join(", ", missing));
        }
        List<Map<String, Object>> manifest = new ArrayList<>(merged.values());
        long total = 0;
        for (Map<String, Object> item : manifest) {
            total += item.get("size") instanceof Number number ? number.longValue() : 0L;
        }
        try {
            byte[] raw = objectMapper.writeValueAsBytes(manifest);
            StoredObject stored = fileStorage.store(prefix + "_manifest.json",
                    new ByteArrayInputStream(raw), raw.length, "application/json");
            dataset.markImported("s3://" + bucket + "/" + prefix, total, stored.checksum(), null);
            datasetRepository.update(dataset);
            log.info("[SERVICE] directUploadFinalize datasetId={} files={} size={}",
                    datasetId, manifest.size(), total);
            return dataset;
        } catch (Exception ex) {
            dataset.markInvalid();
            datasetRepository.update(dataset);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "直传收尾失败: " + ex.getMessage());
        }
    }

    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }

    /** 读取既有 ``_manifest.json`` 到 ``merged``（无则忽略），用于追加上传合并。 */
    private void readExistingManifest(String bucket, String prefix,
                                      Map<String, Map<String, Object>> merged) {
        try (InputStream in = minioTemplate.getObject(bucket, prefix + "_manifest.json")) {
            com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(in);
            if (root.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode node : root) {
                    String path = node.path("path").asText("");
                    if (path.isBlank()) {
                        continue;
                    }
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("path", path);
                    item.put("size", node.path("size").asLong(0));
                    item.put("objectKey", node.hasNonNull("objectKey")
                            ? node.get("objectKey").asText() : prefix + path);
                    if (node.hasNonNull("sha256")) {
                        item.put("sha256", node.get("sha256").asText());
                    }
                    merged.put(path, item);
                }
            }
        } catch (Exception ignored) {
            // 无既有清单（首次上传）
        }
    }

    private String bucket() {
        return minioProperties.getBucket();
    }

    /** 数据集对象前缀：datasets/tenant-{t}/{slug}/v{version}/。 */
    private String prefixOf(Dataset dataset) {
        return datasetPrefix + "/tenant-" + TenantContext.getTenantId()
                + "/" + DatasetPaths.slug(dataset) + "/v" + dataset.getVersion() + "/";
    }

    private String buildKey(Dataset dataset, String path) {
        return prefixOf(dataset) + sanitizeRel(path);
    }

    /** 校验 key 属于该数据集前缀（防越权）。 */
    private void assertKeyOwned(Long datasetId, String key) {
        Dataset dataset = requireDataset(datasetId);
        String prefix = prefixOf(dataset);
        if (key == null || !key.startsWith(prefix)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法对象键");
        }
    }

    /** 归一化相对路径：去绝对/穿越/空段，保留子目录。 */
    private static String sanitizeRel(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "文件路径不能为空");
        }
        String normalized = raw.replace('\\', '/').replaceFirst("^/+", "");
        StringBuilder sb = new StringBuilder();
        for (String segment : normalized.split("/")) {
            if (segment.isEmpty() || segment.equals(".")) {
                continue;
            }
            if (segment.equals("..")) {
                throw new BizException(ErrorCode.INVALID_PARAM, "非法文件路径: " + raw);
            }
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(segment.replaceAll("[\\p{Cntrl}]", "_"));
        }
        if (sb.length() == 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法文件路径: " + raw);
        }
        return sb.toString();
    }
}
