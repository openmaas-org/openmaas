/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 压缩任务响应。 */
@Schema(description = "压缩任务详情")
public record CompressJobResponse(
        @Schema(description = "任务 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "任务名") String name,
        @Schema(description = "源基模 ID") Long sourceModelId,
        @Schema(description = "源制品 ID") Long sourceArtifactId,
        @Schema(description = "方法") String method,
        @Schema(description = "目标量化") String targetQuant,
        @Schema(description = "校准集 ID") Long calibrationDatasetId,
        @Schema(description = "配置 JSON") String configJson,
        @Schema(description = "产物 ID") Long outputArtifactId,
        @Schema(description = "压缩方案 ID") Long planId,
        @Schema(description = "方案执行 ID") Long planRunId,
        @Schema(description = "方案步骤执行 ID") Long planStepRunId,
        @Schema(description = "进度") Integer progress,
        @Schema(description = "状态") String status,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {
}
