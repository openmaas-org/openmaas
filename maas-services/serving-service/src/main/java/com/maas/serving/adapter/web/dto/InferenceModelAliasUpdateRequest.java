/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * 逻辑模型别名更新请求。
 *
 * <p>分层：adapter/web。别名字符串不可变；可启用/停用或切换目标。</p>
 */
@Schema(description = "逻辑模型别名更新请求")
public record InferenceModelAliasUpdateRequest(
        @Schema(description = "说明") @Size(max = 512) String description,
        @Schema(description = "是否启用") Boolean enabled,
        @Schema(description = "目标类型：endpoint/route") String targetType,
        @Schema(description = "目标推理端点/路由 ID") Long targetId) {
}
