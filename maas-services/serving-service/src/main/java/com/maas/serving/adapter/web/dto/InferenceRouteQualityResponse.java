/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 路由 judge 抽样汇总。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "路由 judge 抽样汇总")
public record InferenceRouteQualityResponse(
        @Schema(description = "judge 样本数") int samples,
        @Schema(description = "judge 失败数") int failures,
        @Schema(description = "judge 失败率百分比") double failRate,
        @Schema(description = "业务规则样本数") int ruleSamples,
        @Schema(description = "业务规则失败数") int ruleFailures,
        @Schema(description = "业务规则失败率百分比") double ruleFailRate) {
}
