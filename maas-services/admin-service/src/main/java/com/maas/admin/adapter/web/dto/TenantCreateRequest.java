/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 创建租户请求。 */
@Schema(description = "创建租户请求")
public record TenantCreateRequest(
        @Schema(description = "租户编码") @NotBlank @Size(max = 64) String code,
        @Schema(description = "登录域名，可空") @Size(max = 255) String domain,
        @Schema(description = "租户名称") @NotBlank @Size(max = 128) String name,
        @Schema(description = "描述") @Size(max = 255) String description,
        @Schema(description = "配额 JSON（P4 预留）") String quotaJson,
        @Schema(description = "新用户默认角色码") @Size(max = 64) String defaultRole) {
}
