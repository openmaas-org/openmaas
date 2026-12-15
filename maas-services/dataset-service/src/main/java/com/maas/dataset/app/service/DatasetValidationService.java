/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.minio.ParquetPreview;
import com.maas.dataset.domain.vo.DataFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 数据集内容校验服务。
 *
 * <p>分层：app。按格式做基础校验并统计样本行数：
 * JSONL 逐行解析 JSON；CSV 统计数据行（假设首行表头）；Parquet 暂不做内容解析。
 * 校验不通过不抛异常，返回结果由上层置状态为 invalid。</p>
 */
@Service
public class DatasetValidationService {

    private static final Logger log = LoggerFactory.getLogger(DatasetValidationService.class);

    private final ObjectMapper objectMapper;

    public DatasetValidationService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 校验结果。
     *
     * @param valid    是否通过
     * @param rowCount 样本行数，可空
     * @param message  说明/失败原因
     */
    public record ValidationResult(boolean valid, Long rowCount, String message) {
        /** 通过且无行数（如 parquet）。 */
        public static ValidationResult ok(Long rowCount) {
            return new ValidationResult(true, rowCount, "ok");
        }

        /** 失败。 */
        public static ValidationResult invalid(String message) {
            return new ValidationResult(false, null, message);
        }
    }

    /**
     * 按格式校验输入流。
     *
     * @param format 文件格式，为空按 JSONL 处理
     * @param in     数据流（调用方负责关闭）
     * @return 校验结果
     */
    public ValidationResult validate(DataFormat format, InputStream in) {
        try {
            if (format == DataFormat.CSV) {
                return validateCsv(in);
            }
            if (format == DataFormat.PARQUET) {
                // Parquet 需可 seek 的本地文件，由调用方下载到临时文件后走 validateParquet
                return ValidationResult.ok(null);
            }
            return validateJsonl(in);
        } catch (IOException ex) {
            log.warn("dataset validation io error", ex);
            return ValidationResult.invalid("读取文件失败: " + ex.getMessage());
        }
    }

    /**
     * 校验 Parquet 文件（读 footer 获取行数/schema，无需全量加载内容）。
     *
     * @param file 本地 Parquet 文件
     * @return 校验结果（含行数）
     */
    public ValidationResult validateParquet(File file) {
        try {
            ParquetPreview.Preview preview = ParquetPreview.read(file, 0);
            if (preview.rowCount() <= 0) {
                return ValidationResult.invalid("Parquet 无数据行");
            }
            return ValidationResult.ok(preview.rowCount());
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("dataset parquet validation failed", ex);
            return ValidationResult.invalid("Parquet 解析失败: " + ex.getMessage());
        }
    }

    /** JSONL：逐行必须为合法 JSON 对象，返回行数。 */
    private ValidationResult validateJsonl(InputStream in) throws IOException {
        int lines = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                lines++;
                try {
                    objectMapper.readTree(line);
                } catch (IOException ex) {
                    return ValidationResult.invalid("第 " + lines + " 行不是合法 JSON");
                }
            }
        }
        if (lines == 0) {
            return ValidationResult.invalid("文件为空");
        }
        return ValidationResult.ok((long) lines);
    }

    /** CSV：假设首行为表头，返回数据行数。 */
    private ValidationResult validateCsv(InputStream in) throws IOException {
        int total = 0;
        String header = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                if (header == null) {
                    header = line;
                } else {
                    total++;
                }
            }
        }
        if (header == null) {
            return ValidationResult.invalid("文件为空");
        }
        return ValidationResult.ok((long) total);
    }
}
