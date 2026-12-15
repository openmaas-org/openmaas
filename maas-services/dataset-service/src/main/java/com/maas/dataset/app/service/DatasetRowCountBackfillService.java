/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.minio.MinioTemplate;
import com.maas.common.core.result.PageResult;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * 数据集行数补计/回填：对 row_count 为空且可用的数据集，按文本文件行数统计补全。
 *
 * <p>分层：app。文本类（jsonl/json/csv/txt）按行统计；parquet 用 footer 元数据（ParquetPreview.rowCount）。</p>
 */
@Service
public class DatasetRowCountBackfillService {

    private static final Logger log = LoggerFactory.getLogger(DatasetRowCountBackfillService.class);
    private static final int PAGE_SIZE = 200;
    private static final long MAX_LINES = 50_000_000L;
    private static final List<String> TEXT_EXT = List.of(".jsonl", ".json", ".jsonlines", ".ndjson", ".csv", ".tsv", ".txt");

    private final DatasetRepository datasetRepository;
    private final MinioTemplate minioTemplate;

    public DatasetRowCountBackfillService(DatasetRepository datasetRepository, MinioTemplate minioTemplate) {
        this.datasetRepository = datasetRepository;
        this.minioTemplate = minioTemplate;
    }

    /**
     * 回填行数。
     *
     * @return 更新条数
     */
    @Transactional
    public int backfill() {
        int updated = 0;
        long page = 1;
        while (true) {
            PageResult<Dataset> result = datasetRepository.page(
                    new DatasetQuery(null, null, null, null, null, null, null, null, null, null, null, false), page, PAGE_SIZE);
            if (result.records().isEmpty()) {
                break;
            }
            for (Dataset d : result.records()) {
                boolean rowsMissing = d.getRowCount() == null || d.getRowCount() == 0;
                boolean bytesMissing = d.getSizeBytes() == null || d.getSizeBytes() <= 0;
                if ((!rowsMissing && !bytesMissing) || d.getStorageUri() == null || d.getStorageUri().isBlank()) {
                    continue;
                }
                try {
                    long[] rc = countRowsAndFiles(d.getStorageUri());
                    long rows = rc[0] > 0 ? rc[0] : rc[1];   // 媒体：无文本/parquet 时以文件数计
                    boolean changed = false;
                    if (rowsMissing && rows > 0) {
                        d.setRowCount(rows);
                        changed = true;
                    }
                    if (bytesMissing) {
                        long bytes = sumBytes(d.getStorageUri());
                        if (bytes > 0) {
                            d.setSizeBytes(bytes);
                            changed = true;
                        }
                    }
                    if (changed) {
                        datasetRepository.update(d);
                        updated++;
                    }
                } catch (Exception ex) {  // noqa: BLE001
                    log.warn("[DATASET ROWCOUNT] dataset={} failed: {}", d.getId(), ex.getMessage());
                }
            }
            if (page * PAGE_SIZE >= result.total()) {
                break;
            }
            page++;
        }
        log.info("[DATASET ROWCOUNT BACKFILL] updated={}", updated);
        return updated;
    }

    /**
     * 回填单个数据集：用于扫描报告 totalRows 为 0/为空时兜底。
     *
     * @param datasetId 数据集 ID
     */
    @Transactional
    public void backfillOne(Long datasetId) {
        Dataset d = datasetRepository.findById(datasetId).orElse(null);
        if (d == null || d.getStorageUri() == null || d.getStorageUri().isBlank()) {
            return;
        }
        boolean rowsMissing = d.getRowCount() == null || d.getRowCount() == 0;
        boolean bytesMissing = d.getSizeBytes() == null || d.getSizeBytes() <= 0;
        if (!rowsMissing && !bytesMissing) {
            return;
        }
        try {
            long[] rc = countRowsAndFiles(d.getStorageUri());
            long rows = rc[0] > 0 ? rc[0] : rc[1];
            if (rowsMissing && rows > 0) {
                d.setRowCount(rows);
            }
            if (bytesMissing) {
                long bytes = sumBytes(d.getStorageUri());
                if (bytes > 0) {
                    d.setSizeBytes(bytes);
                }
            }
            datasetRepository.update(d);
            log.info("[DATASET STATS] dataset={} rowCount={} sizeBytes={}",
                    datasetId, d.getRowCount(), d.getSizeBytes());
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[DATASET STATS] dataset={} failed: {}", datasetId, ex.getMessage());
        }
    }

    /** 统计数据前缀内非侧车对象体积。 */
    private long sumBytes(String storageUri) {
        String[] parsed = MinioTemplate.parseUri(storageUri);
        long total = 0;
        for (MinioTemplate.ObjectEntry e : minioTemplate.listObjects(parsed[0], parsed[1])) {
            String base = e.name().toLowerCase(Locale.ROOT);
            base = base.substring(base.lastIndexOf('/') + 1);
            if (base.startsWith("_") || base.startsWith(".")) {
                continue;
            }
            total += Math.max(0, e.size());
        }
        return total;
    }

    /** 返回 [可解析行数, 文件数]（文件数用于媒体数据集：以文件计样）。 */
    private long[] countRowsAndFiles(String storageUri) {
        String[] parsed = MinioTemplate.parseUri(storageUri);
        String bucket = parsed[0];
        String prefix = parsed[1];
        long total = 0;
        long files = 0;
        for (MinioTemplate.ObjectEntry e : minioTemplate.listObjects(bucket, prefix)) {
            String name = e.name().toLowerCase(Locale.ROOT);
            String base = name.substring(name.lastIndexOf('/') + 1);
            if (base.startsWith("_") || base.startsWith(".")) {
                continue;   // 侧车/系统文件不计
            }
            files++;
            if (TEXT_EXT.stream().anyMatch(name::endsWith)) {
                total += countLines(bucket, e.objectKey());
            } else if (name.endsWith(".parquet")) {
                total += countParquetRows(bucket, e.objectKey());
            }
            if (total >= MAX_LINES) {
                break;
            }
        }
        return new long[]{total, files};
    }

    private long countRows(String storageUri) {
        String[] parsed = MinioTemplate.parseUri(storageUri);
        String bucket = parsed[0];
        String prefix = parsed[1];
        long total = 0;
        for (MinioTemplate.ObjectEntry e : minioTemplate.listObjects(bucket, prefix)) {
            String name = e.name().toLowerCase(Locale.ROOT);
            if (TEXT_EXT.stream().anyMatch(name::endsWith)) {
                total += countLines(bucket, e.objectKey());
            } else if (name.endsWith(".parquet")) {
                total += countParquetRows(bucket, e.objectKey());
            } else {
                continue;
            }
            if (total >= MAX_LINES) {
                break;
            }
        }
        return total;
    }

    /** Parquet 行数：下载临时文件后用 footer 元数据读取（不解全量数据）。 */
    private long countParquetRows(String bucket, String objectKey) {
        java.nio.file.Path tmp = null;
        try {
            tmp = java.nio.file.Files.createTempFile("rowcount-", ".parquet");
            try (InputStream in = minioTemplate.getObject(bucket, objectKey)) {
                java.nio.file.Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            com.maas.common.minio.ParquetPreview.Preview pv =
                    com.maas.common.minio.ParquetPreview.read(tmp.toFile(), 1);
            return Math.max(0, pv.rowCount());
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[DATASET ROWCOUNT] parquet count failed {}: {}", objectKey, ex.getMessage());
            return 0;
        } finally {
            if (tmp != null) {
                try {
                    java.nio.file.Files.deleteIfExists(tmp);
                } catch (Exception ignore) {  // noqa: BLE001
                    // ignore
                }
            }
        }
    }

    private long countLines(String bucket, String objectKey) {
        long n = 0;
        try (InputStream in = minioTemplate.getObject(bucket, objectKey);
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            while (reader.readLine() != null) {
                n++;
                if (n >= MAX_LINES) {
                    break;
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[DATASET ROWCOUNT] count failed {}: {}", objectKey, ex.getMessage());
        }
        return n;
    }
}
