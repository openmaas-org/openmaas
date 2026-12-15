/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 路由解析响应。
 */
@Schema(description = "路由解析响应")
public record InferenceRouteResolveResponse(
        @Schema(description = "命中的端点 ID") Long endpointId,
        @Schema(description = "命中分支：stable/canary") String branch,
        @Schema(description = "当前灰度权重") Integer canaryWeight) {
}
