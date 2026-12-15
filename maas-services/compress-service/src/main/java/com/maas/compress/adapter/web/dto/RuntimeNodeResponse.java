/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 运行时节点响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "运行时节点信息")
public record RuntimeNodeResponse(
        @Schema(description = "节点唯一标识") String nodeId,
        @Schema(description = "运行时类型") String runtimeType,
        @Schema(description = "租户 ID") long tenantId,
        @Schema(description = "是否在线") boolean online,
        @Schema(description = "连接时间") OffsetDateTime connectedAt,
        @Schema(description = "最近心跳") OffsetDateTime lastHeartbeatAt,
        @Schema(description = "可承接的压缩方法") List<String> backends) {
}
