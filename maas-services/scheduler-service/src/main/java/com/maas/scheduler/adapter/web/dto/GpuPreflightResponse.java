/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** GPU 准入预检结果（无副作用）。 */
@Schema(description = "GPU 准入预检结果")
public record GpuPreflightResponse(
        @Schema(description = "是否可准入") boolean admitted,
        @Schema(description = "所需显存 MiB") long requiredMb,
        @Schema(description = "当前可用显存 MiB") long availableMb,
        @Schema(description = "推荐节点") String nodeId,
        @Schema(description = "推荐卡序号") int deviceIndex,
        @Schema(description = "拒绝原因，成功为空") String reason) {
}
