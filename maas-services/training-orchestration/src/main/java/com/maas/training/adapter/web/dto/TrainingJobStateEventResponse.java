/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 训练任务状态事件响应（ADR-0009 P5）。分层：adapter/web。 */
@Schema(description = "训练任务状态事件")
public record TrainingJobStateEventResponse(
        @Schema(description = "事件 ID") Long id,
        @Schema(description = "任务 ID") Long jobId,
        @Schema(description = "源状态") String fromState,
        @Schema(description = "目标状态") String toState,
        @Schema(description = "原因码") String reason,
        @Schema(description = "触发者") String actor,
        @Schema(description = "重试次数") Integer attempt,
        @Schema(description = "发生时间") OffsetDateTime createdAt) {
}
