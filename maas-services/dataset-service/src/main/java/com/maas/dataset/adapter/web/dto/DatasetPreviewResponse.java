/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/**
 * 数据集预览响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "数据集预览")
public record DatasetPreviewResponse(
        @Schema(description = "格式: jsonl/csv") String format,
        @Schema(description = "列名") List<String> columns,
        @Schema(description = "行数据") List<Map<String, Object>> rows,
        @Schema(description = "是否因 limit 截断") boolean truncated) {
}
