/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/** GPU 准入预检请求（不创建租约）。 */
@Schema(description = "GPU 准入预检请求")
public record GpuPreflightRequest(
        @Schema(description = "运行时类型，如 model-ollama-worker") @NotBlank String runtimeType,
        @Schema(description = "所需显存 MiB") @Positive int requiredMb,
        @Schema(description = "目标节点；空=自动选择") String nodeId) {
}
