/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 评测任务响应。 */
@Schema(description = "评测任务详情")
public record EvalTaskResponse(
        @Schema(description = "任务 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "任务名") String name,
        @Schema(description = "制品 ID") Long artifactId,
        @Schema(description = "推理实例 ID") Long inferenceInstanceId,
        @Schema(description = "金标集 ID") Long evalSetId,
        @Schema(description = "评测类型") String evalType,
        @Schema(description = "配置 JSON") String metricsConfigJson,
        @Schema(description = "结果 JSON") String metricsResultJson,
        @Schema(description = "分数") BigDecimal score,
        @Schema(description = "门禁通过") Boolean gatePassed,
        @Schema(description = "状态") String status,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "开始时间") OffsetDateTime startedAt,
        @Schema(description = "结束时间") OffsetDateTime finishedAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {
}
