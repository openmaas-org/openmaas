/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * 推理路由策略更新请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "推理路由策略更新请求")
public record InferenceRoutePolicyRequest(
        @Schema(description = "门禁/回滚策略 JSON", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank String gatePolicyJson) {
}
