/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 图像生成 worker 驻留状态。
 *
 * <p>分层：adapter/web。供前端展示在线 worker 与释放显存入口。</p>
 */
@Schema(description = "图像生成 worker 驻留状态")
public record ImageGenWorkerView(
        @Schema(description = "worker 节点 ID") String nodeId,
        @Schema(description = "是否已预留任务槽位") boolean busy,
        @Schema(description = "是否已加载模型") boolean loaded,
        @Schema(description = "已加载基模 digest") String loadedBaseDigest,
        @Schema(description = "支持的最大边长") int maxResolution,
        @Schema(description = "已加载模型标识") String loadedModelId,
        @Schema(description = "当前驻留显存 MiB") Integer loadedVramMb,
        @Schema(description = "峰值显存 MiB") Integer peakVramMb,
        @Schema(description = "模型加载时间") String loadedAt,
        @Schema(description = "最近使用时间") String lastUsedAt,
        @Schema(description = "空闲回收 TTL 秒") Integer idleTtlSeconds) {
}
