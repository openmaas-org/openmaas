/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 更新用户请求（可空字段跳过）。 */
@Schema(description = "更新用户请求")
public record UserUpdateRequest(
        @Schema(description = "显示名") @Size(max = 128) String displayName,
        @Schema(description = "邮箱") @Size(max = 128) String email,
        @Schema(description = "描述") @Size(max = 255) String description,
        @Schema(description = "状态：active/disabled") @Size(max = 16) String status,
        @Schema(description = "角色码列表（非空则覆盖）") List<String> roles) {
}
