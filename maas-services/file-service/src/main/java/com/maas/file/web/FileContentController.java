/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.file.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.minio.ArchiveLister;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.minio.ParquetPreview;
import com.maas.common.web.MinioPublicEndpointResolver;
import com.maas.file.storage.StorageResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件内容服务（前端直连）：仅承接前端不便处理的“重活”。
 *
 * <p>普通正文一律走 MinIO 预签名直链（各业务服务 `/files/url`）；本服务负责：
 * 压缩包列目录/取条目、Parquet 解析、数据集预览、导出清单（预签名）。</p>
 */
@Tag(name = "文件内容")
@RestController
@RequestMapping("/api/v1/files")
public class FileContentController {

    private static final Logger log = LoggerFactory.getLogger(FileContentController.class);

    private static final int MAX_ARCHIVE_ENTRIES = 5000;
    private static final long MAX_ENTRY_BYTES = 32L * 1024 * 1024;
    private static final int MAX_PREVIEW_ROWS = 200;
    private static final int MAX_EXPORT_FILES = 500;

    private final StorageResolver resolver;
    private final MinioTemplate minio;
    private final MinioPublicEndpointResolver publicEndpointResolver;

    public FileContentController(StorageResolver resolver, MinioTemplate minio,
                                 MinioPublicEndpointResolver publicEndpointResolver) {
        this.resolver = resolver;
        this.minio = minio;
        this.publicEndpointResolver = publicEndpointResolver;
    }

    @Operation(summary = "压缩包列目录")
    @GetMapping("/archive")
    public Result<List<Map<String, Object>>> archive(@RequestParam String domain, @RequestParam long id,
                                                     @RequestParam String name) throws IOException {
        long start = System.nanoTime();
        log.info("[FILE] archive start domain={} id={} name={}", domain, id, name);
        String[] bo = resolver.resolveObject(domain, id, name);
        try (InputStream in = minio.getObject(bo[0], bo[1])) {
            List<ArchiveLister.Entry> entries = ArchiveLister.list(name, in, MAX_ARCHIVE_ENTRIES);
            List<Map<String, Object>> out = new ArrayList<>();
            for (ArchiveLister.Entry e : entries) {
                out.add(Map.of("path", e.path(), "size", e.size(), "dir", e.dir()));
            }
            log.info("[FILE] archive done domain={} id={} name={} entries={} costMs={}",
                    domain, id, name, out.size(), elapsedMs(start));
            return Result.ok(out);
        } catch (IOException ex) {
            log.warn("[FILE] archive failed domain={} id={} name={} error={}", domain, id, name, ex.getMessage());
            throw ex;
        }
    }

    @Operation(summary = "压缩包读取单条目（base64 分片）")
    @GetMapping("/archive/content")
    public Result<Map<String, Object>> archiveContent(@RequestParam String domain, @RequestParam long id,
                                                      @RequestParam String name, @RequestParam String entry) throws IOException {
        long start = System.nanoTime();
        log.info("[FILE] archive-content start domain={} id={} name={} entry={}", domain, id, name, entry);
        String[] bo = resolver.resolveObject(domain, id, name);
        try (InputStream in = minio.getObject(bo[0], bo[1])) {
            byte[] bytes = ArchiveLister.extract(name, in, entry, MAX_ENTRY_BYTES);
            boolean binary = looksBinary(bytes);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("name", entry);
            out.put("path", entry);
            out.put("size", (long) bytes.length);
            out.put("offset", 0L);
            out.put("length", bytes.length);
            out.put("eof", true);
            out.put("binary", binary);
            out.put("base64", Base64.getEncoder().encodeToString(bytes));
            log.info("[FILE] archive-content done domain={} id={} name={} entry={} bytes={} binary={} costMs={}",
                    domain, id, name, entry, bytes.length, binary, elapsedMs(start));
            return Result.ok(out);
        }
    }

    @Operation(summary = "Parquet 列预览")
    @GetMapping("/parquet")
    public Result<Map<String, Object>> parquet(@RequestParam String domain, @RequestParam long id,
                                               @RequestParam String name,
                                               @RequestParam(defaultValue = "100") int rows) {
        long start = System.nanoTime();
        log.info("[FILE] parquet start domain={} id={} name={} rows={}", domain, id, name, rows);
        String[] bo = resolver.resolveObject(domain, id, name);
        Path tmp = null;
        try (InputStream in = minio.getObject(bo[0], bo[1])) {
            tmp = Files.createTempFile("maas-pq-", ".parquet");
            Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            ParquetPreview.Preview pv = ParquetPreview.read(tmp.toFile(), Math.max(1, Math.min(rows, 1000)));
            List<Map<String, String>> cols = new ArrayList<>();
            for (ParquetPreview.Column c : pv.columns()) {
                cols.add(Map.of("name", c.name(), "type", c.type()));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("columns", cols);
            out.put("rowCount", pv.rowCount());
            out.put("rows", pv.rows());
            log.info("[FILE] parquet done domain={} id={} name={} rowCount={} columns={} costMs={}",
                    domain, id, name, pv.rowCount(), cols.size(), elapsedMs(start));
            return Result.ok(out);
        } catch (Exception ex) {
            log.warn("[FILE] parquet failed domain={} id={} name={} error={}", domain, id, name, ex.getMessage());
            throw new BizException(ErrorCode.INVALID_PARAM, parquetError(ex));
        } finally {
            if (tmp != null) {
                try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
            }
        }
    }

    @Operation(summary = "数据集预览（前 N 行）")
    @GetMapping("/dataset-preview")
    public Result<Map<String, Object>> datasetPreview(@RequestParam String domain, @RequestParam long id,
                                                      @RequestParam(defaultValue = "50") int rows) throws IOException {
        if (!"dataset".equals(domain)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "dataset-preview 仅支持 domain=dataset");
        }
        String[] bo = resolveDatasetPreviewObject(domain, id);
        Map<String, Object> out = new LinkedHashMap<>();
        try (InputStream in = minio.getObject(bo[0], bo[1]);
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            boolean csv = bo[1].toLowerCase().endsWith(".csv");
            String first = reader.readLine();
            if (csv) {
                out.put("header", first == null ? List.of() : List.of(first.split(",")));
            } else {
                out.put("header", List.of());
            }
            List<String> lines = new ArrayList<>();
            String line;
            int limit = Math.max(1, Math.min(rows, MAX_PREVIEW_ROWS));
            if (!csv && first != null && !first.isBlank()) {
                lines.add(first);
            }
            while (lines.size() < limit && (line = reader.readLine()) != null) {
                lines.add(line);
            }
            out.put("rows", lines);
            return Result.ok(out);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "数据集预览失败: " + ex.getMessage());
        }
    }

    @Operation(summary = "导出清单（预签名直链，避免管理面打包）")
    @GetMapping("/export-bundle")
    public Result<List<Map<String, Object>>> exportBundle(@RequestParam String domain, @RequestParam long id,
                                                          @RequestParam(defaultValue = "3600") long expiry,
                                                          HttpServletRequest request) {
        String uri = resolver.resolveUri(domain, id);
        String prefix = uri.startsWith("s3://") ? uri.substring(5) : uri;
        int slash = prefix.indexOf('/');
        String bucket = prefix.substring(0, slash);
        String base = prefix.substring(slash + 1);
        List<Map<String, Object>> files = new ArrayList<>();
        String publicEndpoint = publicEndpointResolver.resolve(request);
        for (MinioTemplate.ObjectEntry e : minio.listObjects(bucket, base)) {
            if (e.size() == 0) {
                continue;
            }
            files.add(Map.of("name", e.name(),
                    "url", minio.presignGetPublic(bucket, e.objectKey(), expiry, publicEndpoint),
                    "expiresInSeconds", expiry));
            if (files.size() >= MAX_EXPORT_FILES) {
                break;
            }
        }
        return Result.ok(files);
    }


    /** 优先 data/train.csv；否则回退到数据集目录下首个可文本预览的数据文件。 */
    private String[] resolveDatasetPreviewObject(String domain, long id) {
        String uri = resolver.resolveUri(domain, id);
        String prefix = uri.startsWith("s3://") ? uri.substring(5) : uri;
        int slash = prefix.indexOf('/');
        if (slash < 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "数据集存储地址非法: " + uri);
        }
        String bucket = prefix.substring(0, slash);
        String base = prefix.substring(slash + 1);
        String[] fallback = null;
        for (MinioTemplate.ObjectEntry entry : minio.listObjects(bucket, base)) {
            String key = entry.objectKey();
            String lower = key.toLowerCase();
            if (lower.endsWith("/data/train.csv")) {
                return new String[]{bucket, key};
            }
            if (fallback == null && (lower.endsWith(".csv") || lower.endsWith(".jsonl"))) {
                fallback = new String[]{bucket, key};
            }
        }
        return fallback != null ? fallback : new String[]{bucket, base + "data/train.csv"};
    }

    /** 毫秒耗时。 */
    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    /** Parquet 错误转用户可读信息（隐藏临时文件路径，保留可诊断原因）。 */
    private static String parquetError(Exception ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        if (message.contains("is not a Parquet file") || message.contains("Expected magic number")) {
            return "文件不是有效的 Parquet 文件";
        }
        if (message.contains("is not primitive")) {
            return "暂不支持该 Parquet 嵌套类型";
        }
        return "Parquet 解析失败: " + message.replaceAll("file:[^\\s]+\\.parquet", "文件");
    }

    private static boolean looksBinary(byte[] bytes) {
        int n = Math.min(bytes.length, 8192);
        for (int i = 0; i < n; i++) {
            if (bytes[i] == 0) {
                return true;
            }
        }
        return false;
    }
}
