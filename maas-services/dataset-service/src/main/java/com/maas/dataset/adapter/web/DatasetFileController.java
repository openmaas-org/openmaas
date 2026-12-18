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
import com.maas.common.minio.FilePreviewSupport;
import com.maas.dataset.adapter.web.dto.ArchiveEntryResponse;
import com.maas.common.minio.ArchiveLister;
import com.maas.dataset.adapter.web.dto.ParquetPreviewResponse;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.minio.ParquetPreview;
import com.maas.common.minio.StoragePathSupport;
import com.maas.common.web.MinioPublicEndpointResolver;
import com.maas.dataset.adapter.web.dto.DatasetFileTreeResponse;
import com.maas.dataset.adapter.web.dto.FileChunkResponse;
import com.maas.dataset.adapter.web.dto.FileUrlResponse;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * 数据集文件清单与预览。
 *
 * <p>分层：adapter/web。前缀来源：数据集 {@code storageUri} 优先，否则最近导入任务
 * {@code outputUri}——因此**导入过程中也可预览已上传文件**。列表直接列 MinIO 对象，
 * 支持层级目录懒加载。</p>
 */
@Tag(name = "数据集文件", description = "导入产物文件清单、层级浏览与分片预览")
@RestController
@RequestMapping("/api/v1/datasets")
@RequirePermission(module = "dataset", action = "read")
public class DatasetFileController {
    /** 是否允许经管理面转发文件正文（base64）；默认关闭，用预签名直链。 */
    @org.springframework.beans.factory.annotation.Value("${maas.files.content-relay-enabled:false}")
    private boolean contentRelayEnabled;


    private final DatasetRepository datasetRepository;
    private final DatasetImportTaskRepository importTaskRepository;
    private final MinioTemplate minioTemplate;
    private final MinioPublicEndpointResolver publicEndpointResolver;
    private final ObjectMapper objectMapper;

    public DatasetFileController(DatasetRepository datasetRepository,
                                 DatasetImportTaskRepository importTaskRepository,
                                 MinioTemplate minioTemplate,
                                 MinioPublicEndpointResolver publicEndpointResolver,
                                 ObjectMapper objectMapper) {
        this.datasetRepository = datasetRepository;
        this.importTaskRepository = importTaskRepository;
        this.minioTemplate = minioTemplate;
        this.publicEndpointResolver = publicEndpointResolver;
        this.objectMapper = objectMapper;
    }

    /** 文件清单（平铺；导入中返回已上传对象）。 */
    @Operation(summary = "数据集文件清单", description = "列出已上传对象（含导入中部分文件），回退 _manifest.json")
    @GetMapping("/{id}/files")
    public Result<List<Map<String, Object>>> files(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Parameter(description = "包含 _scan/_derivation 等系统文件") @RequestParam(defaultValue = "false") boolean includeSystem) {
        Dataset dataset = requireDataset(id);
        String prefix = resolvePrefix(dataset);
        if (prefix == null) {
            return Result.ok(List.of());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            String[] parsed = MinioTemplate.parseUri(prefix);
            for (MinioTemplate.ObjectEntry entry : minioTemplate.listObjects(parsed[0], parsed[1])) {
                if (isSidecar(entry.name(), includeSystem)) {
                    continue;
                }
                out.add(Map.of("path", entry.name(), "size", entry.size()));
            }
        } catch (Exception ex) {
            out.clear();
        }
        if (out.isEmpty()) {
            return manifestFiles(prefix);
        }
        return Result.ok(out);
    }

    /** 目录层级（懒加载）：返回指定前缀下的直接子目录与文件。 */
    @Operation(summary = "数据集目录层级", description = "层级浏览：返回前缀下直接子目录/文件，支持导入中部分数据")
    @GetMapping("/{id}/files/tree")
    public Result<DatasetFileTreeResponse> tree(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Parameter(description = "相对目录前缀") @RequestParam(defaultValue = "") String prefix,
            @Parameter(description = "包含 _scan/_derivation 等系统文件") @RequestParam(defaultValue = "false") boolean includeSystem) {
        Dataset dataset = requireDataset(id);
        String base = resolvePrefix(dataset);
        if (base == null) {
            return Result.ok(new DatasetFileTreeResponse("", List.of(), List.of()));
        }
        String rel = normalizeDir(prefix);
        String full = base + rel;
        List<DatasetFileTreeResponse.DirEntry> dirs = new ArrayList<>();
        List<DatasetFileTreeResponse.FileEntry> files = new ArrayList<>();
        try {
            String[] parsed = MinioTemplate.parseUri(full);
            for (MinioTemplate.LevelEntry entry : minioTemplate.listLevel(parsed[0], parsed[1])) {
                if (isSidecar(entry.name(), includeSystem)) {
                    continue;
                }
                if (entry.dir()) {
                    dirs.add(new DatasetFileTreeResponse.DirEntry(entry.name(), rel + entry.name() + "/"));
                } else {
                    files.add(new DatasetFileTreeResponse.FileEntry(
                            entry.name(), rel + entry.name(), entry.size(),
                            entry.lastModified() == null ? null : entry.lastModified().toString()));
                }
            }
        } catch (Exception ex) {
            return Result.ok(new DatasetFileTreeResponse(rel, List.of(), List.of()));
        }
        return Result.ok(new DatasetFileTreeResponse(rel, dirs, files));
    }

    /** 读取文件分片（大文件流式预览）。 */
    @Operation(summary = "数据集文件内容分片", description = "按 offset/length 读取对象分片（base64）")
    @GetMapping("/{id}/files/content")
    public Result<FileChunkResponse> content(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Parameter(description = "文件名（相对存储前缀）") @RequestParam String name,
            @Parameter(description = "起始偏移") @RequestParam(defaultValue = "0") long offset,
            @Parameter(description = "分片长度") @RequestParam(defaultValue = "65536") long length) {
        if (!contentRelayEnabled) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.FORBIDDEN,
                    "管理面正文转发已禁用，请使用 /files/url 预签名直链");
        }

        Dataset dataset = requireDataset(id);
        String prefix = resolvePrefix(dataset);
        if (prefix == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        String safe;
        try {
            safe = FilePreviewSupport.sanitizeName(name);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        String[] parsed = MinioTemplate.parseUri(prefix);
        String keyPrefix = parsed[1].endsWith("/")
                ? parsed[1]
                : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0));
        String key = FilePreviewSupport.resolveKey(parsed[1].endsWith("/") ? parsed[1] : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0)), safe);
        try {
            String[] ref = referenceSource(prefix, safe);
            String bucket = ref == null ? parsed[0] : ref[0];
            String objectKey = ref == null ? key : ref[1];
            MinioTemplate.RangeResult range = minioTemplate.getRange(bucket, objectKey, offset, length);
            boolean binary = FilePreviewSupport.looksBinary(range.bytes(), safe);
            return Result.ok(new FileChunkResponse(safe, prefix + safe, range.total(),
                    range.offset(), range.bytes().length, range.eof(), binary,
                    Base64.getEncoder().encodeToString(range.bytes())));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在或不可读");
        }
    }

    /** 生成文件预签名直链。 */
    @Operation(summary = "数据集文件预签名直链")
    @GetMapping("/{id}/files/url")
    public Result<FileUrlResponse> url(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Parameter(description = "文件名") @RequestParam String name,
            @Parameter(description = "有效秒数") @RequestParam(defaultValue = "3600") long expiry,
            HttpServletRequest request) {
        Dataset dataset = requireDataset(id);
        String prefix = resolvePrefix(dataset);
        if (prefix == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        String safe;
        try {
            safe = FilePreviewSupport.sanitizeName(name);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        String[] parsed = MinioTemplate.parseUri(prefix);
        String keyPrefix = parsed[1].endsWith("/")
                ? parsed[1]
                : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0));
        String key = FilePreviewSupport.resolveKey(parsed[1].endsWith("/") ? parsed[1] : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0)), safe);
        long exp = Math.max(60, Math.min(expiry, 86400));
        try {
            String[] ref = referenceSource(prefix, safe);
            String bucket = ref == null ? parsed[0] : ref[0];
            String objectKey = ref == null ? key : ref[1];
            String url = minioTemplate.presignGetPublic(bucket, objectKey, exp,
                    publicEndpointResolver.resolve(request));
            return Result.ok(new FileUrlResponse(safe, url, exp));
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在或不可读");
        }
    }

    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }

    /** 有效存储目录：storageUri 优先，其次最近导入任务 outputUri（导入中可用）；单文件自动取父目录。 */
    private String resolvePrefix(Dataset dataset) {
        String uri = dataset.getStorageUri();
        if (uri == null || uri.isBlank()) {
            uri = importTaskRepository.findLatestByDatasetId(dataset.getId())
                    .map(task -> task.getOutputUri())
                    .filter(out -> out != null && !out.isBlank())
                    .orElse(null);
        }
        return StoragePathSupport.directoryBase(minioTemplate, uri);
    }

    /** 归一化相对目录：去首尾斜杠，非空时补尾斜杠。 */
    private static String normalizeDir(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return "";
        }
        String cleaned = prefix.replace('\\', '/').replaceAll("^/+", "").replaceAll("/+$", "");
        for (String segment : cleaned.split("/")) {
            if (segment.equals("..")) {
                throw new BizException(ErrorCode.INVALID_PARAM, "非法目录: " + prefix);
            }
        }
        return cleaned.isEmpty() ? "" : cleaned + "/";
    }

    /** 内部对象（断点分片/侧车）不作为数据文件展示（`_manifest.json` 可见）。 */
    private static boolean isSidecar(String name, boolean includeSystem) {
        if (name == null || name.isBlank()) {
            return true;
        }
        if (name.endsWith(".part")) {
            return true;
        }
        if (name.startsWith("_resume/") || name.contains("/_resume/")
                || name.equals("_resume") || name.startsWith("_resume")) {
            return true;
        }
        if (includeSystem) {
            return false;
        }
        String base = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        return name.equals("manifest.json")
                || name.equals("_scan") || name.startsWith("_scan/") || name.contains("/_scan/")
                || name.equals("_scan_reports") || name.startsWith("_scan_reports/") || name.contains("/_scan_reports/")
                || name.endsWith("_scan") || name.contains("_scan/")
                || name.equals("_derivation") || name.startsWith("_derivation/") || name.contains("/_derivation/")
                || base.equals("_scan_report.json") || base.equals("_report.json")
                || base.equals("_sbom.cdx.json") || base.equals("_provenance.json")
                || base.equals("_transform_report.json")
                || base.equals("_index.json") || base.equals("_index_report.json");
    }

    /** 解析引用条目（大文件 manifest reference）：返回 [sourceBucket, sourceObjectKey]，无则 null。 */
    private String[] referenceSource(String prefix, String safeName) {
        try {
            String[] p = MinioTemplate.parseUri(prefix + "_manifest.json");
            try (InputStream in = minioTemplate.getObject(p[0], p[1])) {
                JsonNode root = objectMapper.readTree(in);
                if (root.isArray()) {
                    for (JsonNode node : root) {
                        if (safeName.equals(node.path("path").asText())
                                && node.path("reference").asBoolean(false)) {
                            String bucket = node.path("sourceBucket").asText(p[0]);
                            String key = node.path("sourceObjectKey").asText("");
                            if (!key.isBlank()) {
                                return new String[]{bucket, key};
                            }
                        }
                    }
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            // 无 manifest 或读取失败：视为非引用
        }
        return null;
    }

    /** 回退：读取 _manifest.json（无对象时）。 */
    private Result<List<Map<String, Object>>> manifestFiles(String prefix) {
        try {
            String[] parsed = MinioTemplate.parseUri(prefix + "_manifest.json");
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                JsonNode root = objectMapper.readTree(in);
                List<Map<String, Object>> files = new ArrayList<>();
                if (root.isArray()) {
                    for (JsonNode node : root) {
                        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                        m.put("path", node.path("path").asText(""));
                        m.put("size", node.path("size").asLong(0));
                        if (node.path("reference").asBoolean(false)) {
                            m.put("reference", true);
                            m.put("sourceUri", "s3://" + node.path("sourceBucket").asText("")
                                    + "/" + node.path("sourceObjectKey").asText(""));
                        }
                        files.add(m);
                    }
                }
                return Result.ok(files);
            }
        } catch (Exception ex) {
            return Result.ok(List.of());
        }
    }

    /** 压缩包条目列表（只读，不解压落盘）。 */
    @Operation(summary = "压缩包条目列表")
    @GetMapping("/{id}/files/archive")
    public Result<List<ArchiveEntryResponse>> archive(
            @Parameter(description = "文件 ID") @PathVariable Long id,
            @Parameter(description = "压缩包文件名") @RequestParam String name) {
        if (true) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.FORBIDDEN,
                    "该接口已迁移至文件内容服务（file-service）：/api/v1/files/**");
        }

        Dataset dataset = requireDataset(id);
        String uri = resolvePrefix(dataset);
        if (uri == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        String safe;
        try {
            safe = FilePreviewSupport.sanitizeName(name);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        if (!ArchiveLister.isArchive(safe)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的压缩格式");
        }
        String[] parsed = MinioTemplate.parseUri(uri);
        String key = FilePreviewSupport.resolveKey(parsed[1].endsWith("/") ? parsed[1] : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0)), safe);
        try (InputStream in = minioTemplate.getObject(parsed[0], key)) {
            return Result.ok(ArchiveLister.list(safe, in, ArchiveLister.DEFAULT_MAX_ENTRIES).stream()
                    .map(e -> new ArchiveEntryResponse(e.path(), e.size(), e.dir())).toList());
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "压缩包不可读");
        }
    }

    /** 读取压缩包内单条目（上限 maxBytes）。 */
    @Operation(summary = "压缩包条目内容")
    @GetMapping("/{id}/files/archive/content")
    public Result<FileChunkResponse> archiveContent(
            @Parameter(description = "文件 ID") @PathVariable Long id,
            @Parameter(description = "压缩包文件名") @RequestParam String name,
            @Parameter(description = "条目路径") @RequestParam String entry,
            @Parameter(description = "大小上限") @RequestParam(defaultValue = "4194304") long maxBytes) {
        if (true) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.FORBIDDEN,
                    "该接口已迁移至文件内容服务（file-service）：/api/v1/files/**");
        }

        Dataset dataset = requireDataset(id);
        String uri = resolvePrefix(dataset);
        if (uri == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        String safe;
        try {
            safe = FilePreviewSupport.sanitizeName(name);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        String[] parsed = MinioTemplate.parseUri(uri);
        String key = FilePreviewSupport.resolveKey(parsed[1].endsWith("/") ? parsed[1] : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0)), safe);
        try (InputStream in = minioTemplate.getObject(parsed[0], key)) {
            byte[] bytes = ArchiveLister.extract(safe, in, entry, Math.max(1024, maxBytes));
            boolean binary = FilePreviewSupport.looksBinary(bytes, entry);
            return Result.ok(new FileChunkResponse(entry, uri + safe + "!/" + entry,
                    bytes.length, 0, bytes.length, true, binary,
                    Base64.getEncoder().encodeToString(bytes)));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "压缩包条目不可读");
        }
    }


    /** Parquet 只读预览（前 N 行）。 */
    @Operation(summary = "Parquet 预览")
    @GetMapping("/{id}/files/parquet")
    public Result<ParquetPreviewResponse> parquet(
            @Parameter(description = "文件 ID") @PathVariable Long id,
            @Parameter(description = "文件名") @RequestParam String name,
            @Parameter(description = "预览行数") @RequestParam(defaultValue = "100") int rows) {
        if (true) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.FORBIDDEN,
                    "该接口已迁移至文件内容服务（file-service）：/api/v1/files/**");
        }

        Dataset dataset = requireDataset(id);
        String uri = resolvePrefix(dataset);
        if (uri == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        String safe;
        try {
            safe = FilePreviewSupport.sanitizeName(name);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        String[] parsed = MinioTemplate.parseUri(uri);
        String key = FilePreviewSupport.resolveKey(parsed[1].endsWith("/") ? parsed[1] : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0)), safe);
        java.io.File tmp = null;
        try (InputStream in = minioTemplate.getObject(parsed[0], key)) {
            tmp = java.io.File.createTempFile("maas-parquet-", ".parquet");
            java.nio.file.Files.copy(in, tmp.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            ParquetPreview.Preview pv = ParquetPreview.read(tmp, Math.max(1, Math.min(rows, 1000)));
            java.util.List<ParquetPreviewResponse.Column> cols = pv.columns().stream()
                    .map(c -> new ParquetPreviewResponse.Column(c.name(), c.type())).toList();
            return Result.ok(new ParquetPreviewResponse(cols, pv.rowCount(), pv.rows()));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "Parquet 解析失败: " + ex.getMessage());
        } finally {
            if (tmp != null) {
                tmp.delete();
            }
        }
    }

}
