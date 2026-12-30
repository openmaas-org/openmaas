/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 拉取任务响应（进度查询的事实来源）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "拉取任务详情")
public record ModelPullTaskResponse(
        @Schema(description = "任务 ID") Long taskId,
        @Schema(description = "基模 ID") Long baseModelId,
        @Schema(description = "基模名称") String modelName,
        @Schema(description = "来源") String source,
        @Schema(description = "HF 仓库 ID") String repoId,
        @Schema(description = "版本") String revision,
        @Schema(description = "镜像地址快照") String mirrorEndpoint,
        @Schema(description = "状态: pending/running/succeeded/failed/cancelled") String status,
        @Schema(description = "进度 0-100") Integer progress,
        @Schema(description = "总字节数") Long totalBytes,
        @Schema(description = "已下载字节数") Long downloadedBytes,
        @Schema(description = "复用字节（已存在/续传）") Long reusedBytes,
        @Schema(description = "文件总数") Integer totalFiles,
        @Schema(description = "已完成文件数") Integer completedFiles,
        @Schema(description = "对象存储（Silo，MinIO 兼容）输出前缀") String outputUri,
        @Schema(description = "包含文件通配 JSON 数组") String filesJson,
        @Schema(description = "排除文件通配 JSON 数组") String excludePatternsJson,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "开始时间") OffsetDateTime startedAt,
        @Schema(description = "结束时间") OffsetDateTime finishedAt,
        @Schema(description = "自动重试次数") Integer retryCount,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {
}
