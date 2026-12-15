/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.app.service.InferenceStatsService;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 推理端点请求统计趋势。
 *
 * <p>分层：adapter/web。按窗口自动分桶，空桶补零。</p>
 */
@Schema(description = "推理端点请求统计趋势")
public record InferenceStatsSeriesResponse(
        @Schema(description = "统计窗口") String window,
        @Schema(description = "分桶秒数") int bucketSeconds,
        @Schema(description = "趋势点") List<SeriesPoint> points) {

    /**
     * 领域快照 → 响应。
     *
     * @param snapshot 序列快照
     * @return 响应
     */
    public static InferenceStatsSeriesResponse from(InferenceStatsService.SeriesSnapshot snapshot) {
        return new InferenceStatsSeriesResponse(snapshot.window(), snapshot.bucketSeconds(),
                snapshot.points().stream().map(SeriesPoint::from).toList());
    }

    /** 单桶趋势点。 */
    @Schema(description = "单桶趋势点")
    public record SeriesPoint(
            @Schema(description = "桶开始时间") OffsetDateTime time,
            @Schema(description = "请求数") int requests,
            @Schema(description = "错误数") int errors,
            @Schema(description = "p50 延迟毫秒") long p50LatencyMs,
            @Schema(description = "p95 延迟毫秒") long p95LatencyMs,
            @Schema(description = "p50 首 token 延迟毫秒") long p50TtftMs,
            @Schema(description = "p95 首 token 延迟毫秒") long p95TtftMs,
            @Schema(description = "prompt token 数") long promptTokens,
            @Schema(description = "completion token 数") long completionTokens) {

        private static SeriesPoint from(InferenceStatsService.SeriesPoint point) {
            return new SeriesPoint(point.time(), point.requests(), point.errors(),
                    point.p50LatencyMs(), point.p95LatencyMs(), point.p50TtftMs(),
                    point.p95TtftMs(), point.promptTokens(), point.completionTokens());
        }
    }
}
