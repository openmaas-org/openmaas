/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 租户视图。 */
@Schema(description = "租户视图")
public record TenantResponse(
        @Schema(description = "租户 ID") Long id,
        @Schema(description = "编码") String code,
        @Schema(description = "登录域名") String domain,
        @Schema(description = "名称") String name,
        @Schema(description = "状态") String status,
        @Schema(description = "描述") String description,
        @Schema(description = "配额 JSON") String quotaJson,
        @Schema(description = "新用户默认角色码") String defaultRole,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
