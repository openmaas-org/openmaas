/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 训练完整指标响应（解析产物中的 training_metrics.jsonl）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "训练完整指标")
public record TrainingMetricsResponse(
        @Schema(description = "任务 ID") Long taskId,
        @Schema(description = "指标是否可用") boolean available,
        @Schema(description = "不可用说明") String note,
        @Schema(description = "产物文件清单") List<String> files,
        @Schema(description = "指标点（按 step 升序）") List<MetricPoint> points) {

    /**
     * 单条指标点。
     *
     * @param step         训练步
     * @param epoch        轮次
     * @param loss         损失
     * @param learningRate 学习率
     */
    @Schema(description = "指标点")
    public record MetricPoint(
            @Schema(description = "训练步") Integer step,
            @Schema(description = "轮次") Double epoch,
            @Schema(description = "损失") Double loss,
            @Schema(description = "学习率") Double learningRate) {
    }
}
