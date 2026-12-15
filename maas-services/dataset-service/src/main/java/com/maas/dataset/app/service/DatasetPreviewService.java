/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.port.DatasetFileStorage;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DataFormat;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据集预览服务（app 层）。
 *
 * <p>分层：app。从 MinIO 读回文件，按格式解析前 N 行用于展示；JSONL 返回对象行，
 * CSV 返回表头列 + 行对象；Parquet 暂不支持预览。</p>
 */
@Service
public class DatasetPreviewService {

    /** 单次预览最大行数。 */
    private static final int MAX_LIMIT = 100;

    private final DatasetRepository datasetRepository;
    private final DatasetFileStorage fileStorage;
    private final ObjectMapper objectMapper;

    public DatasetPreviewService(DatasetRepository datasetRepository,
                                 DatasetFileStorage fileStorage,
                                 ObjectMapper objectMapper) {
        this.datasetRepository = datasetRepository;
        this.fileStorage = fileStorage;
        this.objectMapper = objectMapper;
    }

    /**
     * 预览结果。
     *
     * @param columns   列名（JSONL 取首行对象字段）
     * @param rows      行数据
     * @param truncated 是否因 limit 截断
     */
    public record PreviewResult(List<String> columns, List<Map<String, Object>> rows, boolean truncated) {
    }

    /**
     * 预览数据集前 N 行。
     *
     * @param id    数据集 ID
     * @param limit 行数（1..100，默认由调用方给定）
     * @return 预览结果
     * @throws BizException 数据集不存在 40400；未上传 40000；Parquet 不支持 40000
     */
    public PreviewResult preview(Long id, int limit) {
        Dataset dataset = datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
        if (dataset.getStorageUri() == null || dataset.getStorageUri().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "尚未上传文件，无法预览");
        }
        int n = Math.max(1, Math.min(limit, MAX_LIMIT));
        try (InputStream in = fileStorage.openByUri(dataset.getStorageUri())) {
            if (dataset.getFormat() == DataFormat.PARQUET) {
                return previewParquet(in, n);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                if (dataset.getFormat() == DataFormat.CSV) {
                    return previewCsv(reader, n);
                }
                return previewJsonl(reader, n);
            }
        } catch (IOException ex) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "读取文件失败");
        }
    }

    /** Parquet 预览：下载到临时文件后按 footer/schema 读前 N 行。 */
    private PreviewResult previewParquet(InputStream in, int limit) throws IOException {
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile("ds-preview-", ".parquet");
        try {
            java.nio.file.Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            com.maas.common.minio.ParquetPreview.Preview preview =
                    com.maas.common.minio.ParquetPreview.read(tmp.toFile(), limit);
            List<String> columns = new ArrayList<>();
            for (com.maas.common.minio.ParquetPreview.Column c : preview.columns()) {
                columns.add(c.name());
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            for (List<String> r : preview.rows()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 0; i < columns.size(); i++) {
                    row.put(columns.get(i), i < r.size() ? r.get(i) : null);
                }
                rows.add(row);
            }
            boolean truncated = preview.rowCount() > rows.size();
            return new PreviewResult(columns, rows, truncated);
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INTERNAL_ERROR, "Parquet 解析失败: " + ex.getMessage());
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // 忽略临时文件清理失败
            }
        }
    }

    /** JSONL 预览：逐行解析 JSON 对象。 */
    private PreviewResult previewJsonl(BufferedReader reader, int limit) throws IOException {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> columns = new ArrayList<>();
        boolean truncated = false;
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            if (rows.size() >= limit) {
                truncated = true;
                break;
            }
            JsonNode node = objectMapper.readTree(line);
            Map<String, Object> row = objectMapper.convertValue(node, Map.class);
            if (columns.isEmpty() && node.isObject()) {
                node.fieldNames().forEachRemaining(columns::add);
            }
            rows.add(row);
        }
        return new PreviewResult(columns, rows, truncated);
    }

    /** CSV 预览：首行表头，后续为数据行（支持双引号转义）。 */
    private PreviewResult previewCsv(BufferedReader reader, int limit) throws IOException {
        String headerLine = reader.readLine();
        if (headerLine == null) {
            return new PreviewResult(List.of(), List.of(), false);
        }
        List<String> columns = splitCsv(headerLine);
        List<Map<String, Object>> rows = new ArrayList<>();
        boolean truncated = false;
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            if (rows.size() >= limit) {
                truncated = true;
                break;
            }
            List<String> values = splitCsv(line);
            Map<String, Object> row = new LinkedHashMap<>();
            for (int i = 0; i < columns.size(); i++) {
                row.put(columns.get(i), i < values.size() ? values.get(i) : null);
            }
            rows.add(row);
        }
        return new PreviewResult(columns, rows, truncated);
    }

    /** 极简 CSV 单行切分，支持双引号包裹与 "" 转义。 */
    private List<String> splitCsv(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields;
    }
}
