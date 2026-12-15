/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 概览视图。 */
@Schema(description = "管理概览")
public record OverviewResponse(
        @Schema(description = "租户数") long tenantCount,
        @Schema(description = "用户数（当前租户）") long userCount,
        @Schema(description = "角色数") long roleCount,
        @Schema(description = "近 24h 审计数") long auditLast24h) {
}
