/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 数据集体积估算响应（primitive long 保持数字类型）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "数据集体积估算")
public record DatasetEstimateResponse(
        @Schema(description = "仓库 ID") String repoId,
        @Schema(description = "是否获取成功") boolean known,
        @Schema(description = "文件数") int fileCount,
        @Schema(description = "总字节数") long totalBytes,
        @Schema(description = "较大文件（前 N）") List<FileSize> largeFiles) {

    /**
     * 单文件大小。
     *
     * @param path 文件路径
     * @param size 字节
     */
    @Schema(description = "文件大小")
    public record FileSize(String path, long size) {
    }
}
