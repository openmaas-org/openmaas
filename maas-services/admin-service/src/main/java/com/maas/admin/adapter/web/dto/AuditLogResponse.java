/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 审计日志视图。 */
@Schema(description = "审计日志视图")
public record AuditLogResponse(
        @Schema(description = "日志 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "操作者 ID") String userId,
        @Schema(description = "操作者") String username,
        @Schema(description = "动作") String action,
        @Schema(description = "资源") String resource,
        @Schema(description = "资源 ID") String resourceId,
        @Schema(description = "详情 JSON") String detailJson,
        @Schema(description = "来源 IP") String ip,
        @Schema(description = "时间") OffsetDateTime createdAt) {
}
