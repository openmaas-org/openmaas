/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** 更新租户请求。 */
@Schema(description = "更新租户请求")
public record TenantUpdateRequest(
        @Schema(description = "名称") @Size(max = 128) String name,
        @Schema(description = "登录域名，空字符串表示清除") @Size(max = 255) String domain,
        @Schema(description = "状态：active/disabled") @Size(max = 16) String status,
        @Schema(description = "配额 JSON") String quotaJson,
        @Schema(description = "描述") @Size(max = 255) String description,
        @Schema(description = "新用户默认角色码") @Size(max = 64) String defaultRole) {
}
