/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 运行时节点响应（只读排障用）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "运行时节点信息")
public record RuntimeNodeResponse(
        @Schema(description = "节点唯一标识") String nodeId,
        @Schema(description = "运行时类型: model-puller 等") String runtimeType,
        @Schema(description = "租户 ID") long tenantId,
        @Schema(description = "是否在线") boolean online,
        @Schema(description = "连接建立时间") OffsetDateTime connectedAt,
        @Schema(description = "最近心跳时间") OffsetDateTime lastHeartbeatAt,
        @Schema(description = "是否具备沙箱能力") Boolean sandboxCapable,
        @Schema(description = "扫描工具版本（tool→version）") java.util.Map<String, String> toolVersions,
        @Schema(description = "在途任务数") int activeTaskCount,
        @Schema(description = "在途任务 ID 列表") java.util.List<String> runningTasks) {
}
