/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 批量确认清理孤儿租约请求。
 *
 * @param ids    租约 ID 列表
 * @param reason 确认原因
 */
@Schema(description = "批量确认清理孤儿租约")
public record GpuLeaseBatchAckRequest(
        @Schema(description = "租约 ID 列表") @NotEmpty List<Long> ids,
        @Schema(description = "确认原因") @NotBlank String reason) {
}
