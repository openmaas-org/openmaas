/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 质量中心总览：最新 gate/judge + golden 报告列表。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "压缩质量总览")
public record QualityOverviewResponse(
        @Schema(description = "profile") String profileRef,
        @Schema(description = "最新 gate 报告") QualityReportResponse gate,
        @Schema(description = "最新 judge 报告") QualityReportResponse judge,
        @Schema(description = "golden 报告列表") List<QualityReportResponse> golden) {
}
