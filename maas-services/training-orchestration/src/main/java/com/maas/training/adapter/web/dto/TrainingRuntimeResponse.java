/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 训练运行时进度响应（实时阶段/指标点/日志）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "训练运行时进度")
public record TrainingRuntimeResponse(
        @Schema(description = "任务 ID") Long taskId,
        @Schema(description = "是否有实时数据") boolean available,
        @Schema(description = "当前阶段") String phase,
        @Schema(description = "总进度 0-100") int progress,
        @Schema(description = "当前 step") Long step,
        @Schema(description = "总 step") Long totalSteps,
        @Schema(description = "最新指标（loss/learningRate/gradNorm/epoch/elapsed/eta）")
        Map<String, Object> metrics,
        @Schema(description = "逐 step 指标点") List<MetricPoint> points,
        @Schema(description = "运行日志") List<LogLine> logs) {

    /** 指标点。 */
    @Schema(description = "指标点")
    public record MetricPoint(
            @Schema(description = "step") long step,
            @Schema(description = "epoch") Double epoch,
            @Schema(description = "loss") Double loss,
            @Schema(description = "学习率") Double learningRate,
            @Schema(description = "梯度范数") Double gradNorm) {
    }

    /** 日志行。 */
    @Schema(description = "日志行")
    public record LogLine(
            @Schema(description = "时间") OffsetDateTime time,
            @Schema(description = "级别") String level,
            @Schema(description = "内容") String message) {
    }
}
