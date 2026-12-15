/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** 更新角色请求（不可改：code/tenantId/is_system）。 */
@Schema(description = "更新角色请求")
public record RoleUpdateRequest(
        @Schema(description = "显示名") @Size(max = 128) String name,
        @Schema(description = "描述") @Size(max = 255) String description,
        @Schema(description = "权限 JSON") String permissions) {
}
