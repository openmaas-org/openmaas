/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 角色视图。 */
@Schema(description = "角色视图")
public record RoleResponse(
        @Schema(description = "角色 ID") Long id,
        @Schema(description = "租户 ID（0=内置）") Long tenantId,
        @Schema(description = "角色码") String code,
        @Schema(description = "显示名") String name,
        @Schema(description = "描述") String description,
        @Schema(description = "是否系统内置") Boolean isSystem,
        @Schema(description = "权限 JSON") String permissions,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
