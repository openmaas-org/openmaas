/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Parquet 预览响应（列 + 行数 + 前 N 行）。
 *
 * @param columns  列定义
 * @param rowCount 总行数
 * @param rows     预览行
 */
@Schema(description = "Parquet 预览")
public record ParquetPreviewResponse(
        @Schema(description = "列") List<Column> columns,
        @Schema(description = "总行数") long rowCount,
        @Schema(description = "预览行") List<List<String>> rows) {

    /** 列定义。 */
    @Schema(description = "列")
    public record Column(@Schema(description = "列名") String name,
                         @Schema(description = "类型") String type) {
    }
}
