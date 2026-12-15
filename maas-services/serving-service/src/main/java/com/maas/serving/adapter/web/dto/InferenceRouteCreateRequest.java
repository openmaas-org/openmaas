/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 推理路由创建请求。
 *
 * @param name 路由名
 * @param stableEndpointId 稳定端点 ID
 * @param canaryEndpointId 灰度端点 ID
 * @param canaryWeight 初始灰度权重 0-100
 * @param stickyKey 粘性键：session/user/tenant
 * @param gatePolicyJson 门禁/回滚策略 JSON
 */
public record InferenceRouteCreateRequest(
        @Schema(description = "路由名") @NotBlank @Size(max = 128) String name,
        @Schema(description = "稳定端点 ID") @NotNull Long stableEndpointId,
        @Schema(description = "灰度端点 ID") @NotNull Long canaryEndpointId,
        @Schema(description = "初始灰度权重 0-100") @Min(0) @Max(100) Integer canaryWeight,
        @Schema(description = "粘性键：session/user/tenant") @Size(max = 16) String stickyKey,
        @Schema(description = "门禁/回滚策略 JSON") String gatePolicyJson) {
}
