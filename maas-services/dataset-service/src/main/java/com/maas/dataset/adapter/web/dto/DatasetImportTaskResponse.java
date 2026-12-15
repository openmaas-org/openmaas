/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 数据集导入任务响应。 */
@Schema(description = "数据集导入任务详情")
public record DatasetImportTaskResponse(
        @Schema(description = "任务 ID") Long taskId,
        @Schema(description = "数据集 ID") Long datasetId,
        @Schema(description = "来源") String source,
        @Schema(description = "HF 仓库 ID") String repoId,
        @Schema(description = "版本") String revision,
        @Schema(description = "状态") String status,
        @Schema(description = "进度 0-100") Integer progress,
        @Schema(description = "已上传字节") Long downloadedBytes,
        @Schema(description = "总字节") Long totalBytes,
        @Schema(description = "复用字节（续传/已存在，不计速率）") Long reusedBytes,
        @Schema(description = "完成文件数") Integer completedFiles,
        @Schema(description = "文件总数") Integer totalFiles,
        @Schema(description = "产物前缀") String outputUri,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "开始时间") OffsetDateTime startedAt,
        @Schema(description = "结束时间") OffsetDateTime finishedAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {
}
