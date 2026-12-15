/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * GPU 策略更新请求（M2）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "GPU 策略更新请求")
public record GpuPolicyUpdateRequest(
        @Schema(description = "范围键：global 留空；runtime=运行时类型；endpoint=端点 ID")
        @Size(max = 128) String scopeKey,

        @Schema(description = "推理空闲卸载阈值（秒），0=禁用", example = "300", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull @Min(0) Integer idleTtlSeconds,

        @Schema(description = "是否允许请求到达自动唤醒（默认 false）")
        Boolean wakeOnRequest,

        @Schema(description = "最大并发冷启动数（默认 2）")
        @Min(1) Integer maxConcurrentWakeups,

        @Schema(description = "是否允许释放/暂停训练任务（默认 false）")
        Boolean unfreeTraining) {
}
