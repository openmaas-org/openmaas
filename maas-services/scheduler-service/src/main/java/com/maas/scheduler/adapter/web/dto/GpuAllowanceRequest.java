/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * 设备级未纳管基线设置请求。
 *
 * @param allowanceMb 允许的设备级基线（MiB）
 * @param reason 管理员确认原因
 */
@Schema(description = "设备级未纳管基线设置请求")
public record GpuAllowanceRequest(
        @Schema(description = "设备级基线 MiB") @Min(0) long allowanceMb,
        @Schema(description = "确认原因") @NotBlank String reason) {
}
