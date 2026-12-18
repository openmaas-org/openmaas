/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web;

import com.maas.basemodel.adapter.web.dto.FileChunkResponse;
import com.maas.basemodel.adapter.web.dto.FileUrlResponse;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.minio.FilePreviewSupport;
import com.maas.basemodel.adapter.web.dto.ArchiveEntryResponse;
import com.maas.common.minio.ArchiveLister;
import com.maas.basemodel.adapter.web.dto.ParquetPreviewResponse;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.minio.ParquetPreview;
import com.maas.common.minio.StoragePathSupport;
import com.maas.common.web.MinioPublicEndpointResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;

import java.util.ArrayList;
import java.io.InputStream;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基模文件清单与内容预览。
 *
 * <p>分层：adapter/web。基于 {@code modelUri} 前缀列举对象并按需读取分片。</p>
 */
@Tag(name = "基模文件", description = "读取基模模型文件清单与内容（分片）")
@RestController
@RequestMapping("/api/v1/base-models")
public class BaseModelFileController {
    /** 是否允许经管理面转发文件正文（base64）；默认关闭，用预签名直链。 */
    @org.springframework.beans.factory.annotation.Value("${maas.files.content-relay-enabled:false}")
    private boolean contentRelayEnabled;


    private final BaseModelRepository baseModelRepository;
    private final MinioTemplate minioTemplate;
    private final ModelPullTaskRepository pullTaskRepository;
    private final MinioPublicEndpointResolver publicEndpointResolver;
    private final String modelBucket;
    private final String modelPrefix;

    public BaseModelFileController(BaseModelRepository baseModelRepository,
                                   MinioTemplate minioTemplate,
                                   ModelPullTaskRepository pullTaskRepository,
                                   MinioPublicEndpointResolver publicEndpointResolver,
                                   @org.springframework.beans.factory.annotation.Value("${maas.storage.model-bucket:maas-models}")
                                   String modelBucket,
                                   @org.springframework.beans.factory.annotation.Value("${maas.storage.model-prefix:base-models}")
                                   String modelPrefix) {
        this.baseModelRepository = baseModelRepository;
        this.minioTemplate = minioTemplate;
        this.pullTaskRepository = pullTaskRepository;
        this.publicEndpointResolver = publicEndpointResolver;
        this.modelBucket = modelBucket;
        this.modelPrefix = modelPrefix;
    }

    /** 解析文件清单前缀：优先 modelUri；拉取中（未写 modelUri）回退到最新任务推导的存储前缀。 */
    private String resolveModelUri(BaseModel model) {
        if (model.getModelUri() != null && !model.getModelUri().isBlank()) {
            return StoragePathSupport.directoryBase(minioTemplate, model.getModelUri());
        }
        String fallback = pullTaskRepository.findLatestByBaseModelId(model.getId())
                .map(task -> {
                    String repo = (task.getRepoId() == null || task.getRepoId().isBlank()) ? "unknown" : task.getRepoId();
                    String rev = (task.getRevision() == null || task.getRevision().isBlank()) ? "main" : task.getRevision();
                    return "s3://" + modelBucket + "/" + modelPrefix
                            + "/tenant-" + TenantContext.getTenantId() + "/" + repo + "/" + rev + "/";
                })
                .orElse(null);
        return StoragePathSupport.directoryBase(minioTemplate, fallback);
    }

    /**
     * 模型文件清单（列举 modelUri 前缀）。
     *
     * @param id 基模 ID
     * @return 文件列表（name/size）
     */
    @Operation(summary = "基模文件清单", description = "列举 modelUri 前缀下所有对象")
    @GetMapping("/{id}/files")
    public Result<List<Map<String, Object>>> files(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Parameter(description = "包含系统文件") @RequestParam(defaultValue = "false") boolean includeSystem) {
        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        String uri = resolveModelUri(model);
        if (uri == null || uri.isBlank()) {
            return Result.ok(List.of());
        }
        String[] parsed = MinioTemplate.parseUri(uri);
        List<Map<String, Object>> files = new ArrayList<>();
        try {
            for (MinioTemplate.ObjectEntry entry : minioTemplate.listObjects(parsed[0], parsed[1])) {
                if (isSidecar(entry.name(), includeSystem)) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", entry.name());
                item.put("size", entry.size());
                files.add(item);
            }
        } catch (Exception ex) {
            return Result.ok(List.of());
        }
        return Result.ok(files);
    }

    /** 目录层级（懒加载）：返回前缀下直接子目录与文件。 */
    @Operation(summary = "基模目录层级", description = "层级浏览：返回前缀下直接子目录/文件，支持拉取中部分数据")
    @GetMapping("/{id}/files/tree")
    public Result<com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse> tree(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Parameter(description = "相对目录前缀") @RequestParam(defaultValue = "") String prefix,
            @Parameter(description = "包含 _scan/_report 等系统文件") @RequestParam(defaultValue = "false") boolean includeSystem) {
        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        String uri = resolveModelUri(model);
        if (uri == null || uri.isBlank()) {
            return Result.ok(new com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse(
                    "", List.of(), List.of()));
        }
        String rel = normalizeDir(prefix);
        String[] parsed = MinioTemplate.parseUri(uri);
        String base = parsed[1].endsWith("/") ? parsed[1] : parsed[1] + "/";
        List<com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse.DirEntry> dirs = new ArrayList<>();
        List<com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse.FileEntry> files = new ArrayList<>();
        try {
            for (MinioTemplate.LevelEntry entry : minioTemplate.listLevel(parsed[0], base + rel)) {
                if (isSidecar(entry.name(), includeSystem)) {
                    continue;
                }
                if (entry.dir()) {
                    dirs.add(new com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse.DirEntry(
                            entry.name(), rel + entry.name() + "/"));
                } else {
                    files.add(new com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse.FileEntry(
                            entry.name(), rel + entry.name(), entry.size(),
                            entry.lastModified() == null ? null : entry.lastModified().toString()));
                }
            }
        } catch (Exception ex) {
            return Result.ok(new com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse(
                    rel, List.of(), List.of()));
        }
        return Result.ok(new com.maas.basemodel.adapter.web.dto.BaseModelFileTreeResponse(rel, dirs, files));
    }

    /** 归一化相对目录：去首尾斜杠，非空补尾斜杠；拒绝 `..`。 */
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

    /** 内部对象（断点分片/扫描报告/SBOM/溯源等）默认不作为模型数据展示。 */
    private static boolean isSidecar(String name, boolean includeSystem) {
        if (name == null || name.isBlank()) {
            return true;
        }
        if (name.endsWith(".part") || name.startsWith("_resume") || name.contains("/_resume")) {
            return true;
        }
        if (includeSystem) {
            return false;
        }
        String base = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        return name.equals("_scan") || name.startsWith("_scan/") || name.contains("/_scan/")
                || name.equals("_scan_reports") || name.startsWith("_scan_reports/") || name.contains("/_scan_reports/")
                || base.equals("_scan_report.json") || base.equals("_report.json")
                || base.equals("_sbom.cdx.json") || base.equals("_provenance.json");
    }

    /**
     * 读取模型文件分片。
     *
     * @param id     基模 ID
     * @param name   文件名（相对存储前缀）
     * @param offset 起始偏移
     * @param length 分片长度
     * @return 分片内容（base64）
     */
    @Operation(summary = "基模文件内容分片", description = "按 offset/length 读取对象分片（base64）")
    @GetMapping("/{id}/files/content")
    public Result<FileChunkResponse> content(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Parameter(description = "文件名") @RequestParam String name,
            @Parameter(description = "起始偏移") @RequestParam(defaultValue = "0") long offset,
            @Parameter(description = "分片长度") @RequestParam(defaultValue = "65536") long length) {
        if (!contentRelayEnabled) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.FORBIDDEN,
                    "管理面正文转发已禁用，请使用 /files/url 预签名直链");
        }

        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        String uri = resolveModelUri(model);
        if (uri == null || uri.isBlank()) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        String safe;
        try {
            safe = FilePreviewSupport.sanitizeName(name);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        String[] parsed = MinioTemplate.parseUri(uri);
        String keyPrefix = parsed[1].endsWith("/")
                ? parsed[1]
                : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0));
        String key = FilePreviewSupport.resolveKey(parsed[1].endsWith("/") ? parsed[1] : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0)), safe);
        try {
            MinioTemplate.RangeResult range = minioTemplate.getRange(parsed[0], key, offset, length);
            boolean binary = FilePreviewSupport.looksBinary(range.bytes(), safe);
            return Result.ok(new FileChunkResponse(safe, uri + safe, range.total(),
                    range.offset(), range.bytes().length, range.eof(), binary,
                    Base64.getEncoder().encodeToString(range.bytes())));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在或不可读");
        }
    }

    /** 生成文件预签名直链（图像/音视频/PDF 等浏览器直读）。 */
    @Operation(summary = "基模文件预签名直链")
    @GetMapping("/{id}/files/url")
    public Result<FileUrlResponse> url(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Parameter(description = "文件名") @RequestParam String name,
            @Parameter(description = "有效秒数") @RequestParam(defaultValue = "3600") long expiry,
            HttpServletRequest request) {
        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        String uri = resolveModelUri(model);
        if (uri == null || uri.isBlank()) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        String safe;
        try {
            safe = FilePreviewSupport.sanitizeName(name);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        String[] parsed = MinioTemplate.parseUri(uri);
        String keyPrefix = parsed[1].endsWith("/")
                ? parsed[1]
                : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0));
        String key = FilePreviewSupport.resolveKey(parsed[1].endsWith("/") ? parsed[1] : parsed[1].substring(0, Math.max(parsed[1].lastIndexOf('/') + 1, 0)), safe);
        long exp = Math.max(60, Math.min(expiry, 86400));
        try {
            String url = minioTemplate.presignGetPublic(parsed[0], key, exp,
                    publicEndpointResolver.resolve(request));
            return Result.ok(new FileUrlResponse(safe, url, exp));
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在或不可读");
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

        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        String uri = resolveModelUri(model);
        if (uri == null || uri.isBlank()) {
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

        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        String uri = resolveModelUri(model);
        if (uri == null || uri.isBlank()) {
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

        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        String uri = resolveModelUri(model);
        if (uri == null || uri.isBlank()) {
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
