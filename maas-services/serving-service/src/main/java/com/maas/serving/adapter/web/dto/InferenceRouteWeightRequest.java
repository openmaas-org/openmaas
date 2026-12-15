/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 推理路由权重调整请求。
 *
 * @param weight 灰度权重 0-100；0=回滚，100=全量
 */
public record InferenceRouteWeightRequest(
        @Schema(description = "灰度权重 0-100") @NotNull @Min(0) @Max(100) Integer weight) {
}
