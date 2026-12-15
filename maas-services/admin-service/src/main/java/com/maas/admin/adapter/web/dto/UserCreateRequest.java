/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 创建用户请求。 */
@Schema(description = "创建用户请求")
public record UserCreateRequest(
        @Schema(description = "租户 ID", example = "0") Long tenantId,
        @Schema(description = "登录名") @NotBlank @Size(max = 64) String username,
        @Schema(description = "显示名") @Size(max = 128) String displayName,
        @Schema(description = "邮箱") @Size(max = 128) String email,
        @Schema(description = "描述") @Size(max = 255) String description,
        @Schema(description = "初始密码") @NotBlank @Size(min = 8, max = 64) String password,
        @Schema(description = "角色码列表") List<String> roles,
        @Schema(description = "是否平台管理员") Boolean platformAdmin) {
}
