/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 孤儿租约确认清理请求。
 *
 * @param reason 管理员确认原因
 */
@Schema(description = "孤儿租约确认清理请求")
public record GpuLeaseAckRequest(
        @Schema(description = "确认原因") @NotBlank @Size(max = 128) String reason) {
}
