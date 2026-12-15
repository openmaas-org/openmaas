/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.app.service.InferenceStatsService;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 推理端点请求统计响应。
 *
 * <p>分层：adapter/web。统计来自内存窗口，重启后重置。</p>
 */
@Schema(description = "推理端点请求统计")
public record InferenceStatsResponse(
        @Schema(description = "统计窗口：1h/6h/24h/all") String window,
        @Schema(description = "请求数") int requests,
        @Schema(description = "错误数") int errors,
        @Schema(description = "错误率百分比") double errorRate,
        @Schema(description = "p50 延迟毫秒") long p50LatencyMs,
        @Schema(description = "p95 延迟毫秒") long p95LatencyMs,
        @Schema(description = "p50 首 token 延迟毫秒") long p50TtftMs,
        @Schema(description = "p95 首 token 延迟毫秒") long p95TtftMs,
        @Schema(description = "prompt token 数") long promptTokens,
        @Schema(description = "completion token 数") long completionTokens,
        @Schema(description = "当前并发") int currentConcurrency,
        @Schema(description = "启动以来最大并发") int maxConcurrency,
        @Schema(description = "窗口内 cold 唤醒次数") int coldWakes,
        @Schema(description = "窗口内平均生成吞吐 tokens/s") double tokensPerSecond) {

    /**
     * 统计快照 → 响应。
     *
     * @param snapshot 快照
     * @return 响应
     */
    public static InferenceStatsResponse from(InferenceStatsService.StatsSnapshot snapshot) {
        return new InferenceStatsResponse(
                snapshot.window(), snapshot.requests(), snapshot.errors(), snapshot.errorRate(),
                snapshot.p50LatencyMs(), snapshot.p95LatencyMs(),
                snapshot.p50TtftMs(), snapshot.p95TtftMs(), snapshot.promptTokens(),
                snapshot.completionTokens(), snapshot.currentConcurrency(),
                snapshot.maxConcurrency(), snapshot.coldWakes(), snapshot.tokensPerSecond());
    }
}
