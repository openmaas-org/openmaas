/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web;

import com.maas.artifact.adapter.web.dto.FileChunkResponse;
import com.maas.artifact.adapter.web.dto.FileUrlResponse;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.minio.FilePreviewSupport;
import com.maas.artifact.adapter.web.dto.ArchiveEntryResponse;
import com.maas.common.minio.ArchiveLister;
import com.maas.artifact.adapter.web.dto.ParquetPreviewResponse;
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

import java.io.InputStream;
import java.util.Base64;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 制品文件内容预览（分片）。
 *
 * <p>分层：adapter/web。按 {@code storageUri} 前缀 + 文件名读取 MinIO 对象分片。</p>
 */
@Tag(name = "制品文件", description = "读取制品产物文件内容（分片）")
@RestController
@RequestMapping("/api/v1/artifacts")
public class ArtifactFileController {
    /** 是否允许经管理面转发文件正文（base64）；默认关闭，用预签名直链。 */
    @org.springframework.beans.factory.annotation.Value("${maas.files.content-relay-enabled:false}")
    private boolean contentRelayEnabled;


    private final ModelArtifactRepository artifactRepository;
    private final MinioTemplate minioTemplate;
    private final MinioPublicEndpointResolver publicEndpointResolver;

    public ArtifactFileController(ModelArtifactRepository artifactRepository,
                                  MinioTemplate minioTemplate,
                                  MinioPublicEndpointResolver publicEndpointResolver) {
        this.artifactRepository = artifactRepository;
        this.minioTemplate = minioTemplate;
        this.publicEndpointResolver = publicEndpointResolver;
    }

    /** 制品存储目录：单文件 URI 自动取父目录。 */
    private String resolveUri(ModelArtifact artifact) {
        return StoragePathSupport.directoryBase(minioTemplate, artifact.getStorageUri());
    }

    /**
     * 制品文件清单（含大小），基于 storageUri 前缀列举对象。
     *
     * @param id 制品 ID
     * @return 文件列表（name/size）
     */
    @Operation(summary = "制品文件清单", description = "列举 storageUri 前缀下所有对象（含大小）")
    @GetMapping("/{id}/files")
    public Result<List<Map<String, Object>>> files(
            @Parameter(description = "制品 ID") @PathVariable Long id) {
        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        String uri = resolveUri(artifact);
        if (uri == null) {
            return Result.ok(List.of());
        }
        String[] parsed = MinioTemplate.parseUri(uri);
        List<Map<String, Object>> files = new ArrayList<>();
        try {
            for (MinioTemplate.ObjectEntry entry : minioTemplate.listObjects(parsed[0], parsed[1])) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", entry.name());
                item.put("size", entry.size());
                if (entry.lastModified() != null) {
                    item.put("lastModified", entry.lastModified().toString());
                }
                files.add(item);
            }
        } catch (Exception ex) {
            return Result.ok(List.of());
        }
        return Result.ok(files);
    }

    /**
     * 读取制品文件分片。
     *
     * @param id     制品 ID
     * @param name   文件名（相对存储前缀）
     * @param offset 起始偏移
     * @param length 分片长度
     * @return 分片内容（base64）
     */
    @Operation(summary = "制品文件内容分片", description = "按 offset/length 读取对象分片（base64）")
    @GetMapping("/{id}/files/content")
    public Result<FileChunkResponse> content(
            @Parameter(description = "制品 ID") @PathVariable Long id,
            @Parameter(description = "文件名") @RequestParam String name,
            @Parameter(description = "起始偏移") @RequestParam(defaultValue = "0") long offset,
            @Parameter(description = "分片长度") @RequestParam(defaultValue = "65536") long length) {
        if (!contentRelayEnabled) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.FORBIDDEN,
                    "管理面正文转发已禁用，请使用 /files/url 预签名直链");
        }

        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        String uri = resolveUri(artifact);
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
        String key = FilePreviewSupport.resolveKey(parsed[1], safe);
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

    /** 生成文件预签名直链。 */
    @Operation(summary = "制品文件预签名直链")
    @GetMapping("/{id}/files/url")
    public Result<FileUrlResponse> url(
            @Parameter(description = "制品 ID") @PathVariable Long id,
            @Parameter(description = "文件名") @RequestParam String name,
            @Parameter(description = "有效秒数") @RequestParam(defaultValue = "900") long expiry,
            HttpServletRequest request) {
        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        String uri = resolveUri(artifact);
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
        String key = FilePreviewSupport.resolveKey(parsed[1], safe);
        long exp = Math.max(300, Math.min(expiry, 900));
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

        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        String uri = resolveUri(artifact);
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
        String key = FilePreviewSupport.resolveKey(parsed[1], safe);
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

        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        String uri = resolveUri(artifact);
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
        String key = FilePreviewSupport.resolveKey(parsed[1], safe);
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

        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        String uri = resolveUri(artifact);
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
        String key = FilePreviewSupport.resolveKey(parsed[1], safe);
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
