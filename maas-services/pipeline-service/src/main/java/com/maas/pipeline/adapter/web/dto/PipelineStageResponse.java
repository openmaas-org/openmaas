/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 流水线阶段响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "流水线阶段")
public record PipelineStageResponse(
        @Schema(description = "阶段键") String stageKey,
        @Schema(description = "阶段名称") String stageName,
        @Schema(description = "顺序") Integer stageOrder,
        @Schema(description = "状态") String status,
        @Schema(description = "是否复用") Boolean reused,
        @Schema(description = "来源类型") String sourceType,
        @Schema(description = "来源 ID") Long sourceId,
        @Schema(description = "执行次数") Integer attempt,
        @Schema(description = "实际执行节点") String nodeId,
        @Schema(description = "开始时间") OffsetDateTime startedAt,
        @Schema(description = "结束时间") OffsetDateTime finishedAt,
        @Schema(description = "错误码") String errorCode,
        @Schema(description = "错误信息") String errorMessage,
        @Schema(description = "阶段指标 JSON") String metricsJson) {
}
