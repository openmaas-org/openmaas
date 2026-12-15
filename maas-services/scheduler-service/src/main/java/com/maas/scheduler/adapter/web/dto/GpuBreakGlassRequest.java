/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * GPU break-glass 开启请求。
 *
 * @param reason 开启原因
 * @param budgetMb 静态预算（MiB）
 * @param durationSeconds 有效时长（秒，最多 900）
 */
@Schema(description = "GPU break-glass 开启请求")
public record GpuBreakGlassRequest(
        @Schema(description = "开启原因") @NotBlank String reason,
        @Schema(description = "静态预算 MiB") @Min(1) long budgetMb,
        @Schema(description = "有效时长秒，最多 900") @Min(1) @Max(900) int durationSeconds) {
}
