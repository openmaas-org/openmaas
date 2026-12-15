/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/** 用户视图。 */
@Schema(description = "用户视图")
public record UserResponse(
        @Schema(description = "用户 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "登录名") String username,
        @Schema(description = "显示名") String displayName,
        @Schema(description = "邮箱") String email,
        @Schema(description = "描述") String description,
        @Schema(description = "状态") String status,
        @Schema(description = "是否平台管理员") Boolean isPlatformAdmin,
        @Schema(description = "是否需改密") Boolean mustChangePassword,
        @Schema(description = "最后登录时间") OffsetDateTime lastLoginAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "角色码") List<String> roles) {
}
