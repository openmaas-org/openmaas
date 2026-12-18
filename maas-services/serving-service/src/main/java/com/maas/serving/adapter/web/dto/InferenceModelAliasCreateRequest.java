/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 逻辑模型别名创建请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "逻辑模型别名创建请求")
public record InferenceModelAliasCreateRequest(
        @Schema(description = "逻辑模型别名")
        @NotBlank @Size(max = 128)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:/-]{0,127}$",
                message = "仅支持字母/数字/._:/- 且以字母或数字开头") String alias,
        @Schema(description = "目标类型：endpoint/route") @NotBlank String targetType,
        @Schema(description = "目标推理端点/路由 ID") @NotNull Long targetId,
        @Schema(description = "说明") @Size(max = 512) String description) {
}
