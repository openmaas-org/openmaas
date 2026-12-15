/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 修改密码请求。 */
@Schema(description = "修改密码请求")
public record ChangePasswordRequest(
        @Schema(description = "旧密码") @NotBlank String oldPassword,
        @Schema(description = "新密码") @NotBlank @Size(min = 8, max = 64) String newPassword) {
}
