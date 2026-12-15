/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 模型配置视图。
 *
 * <p>分层：adapter/web。绝不返回 API Key 明文，仅回掩码与是否已配置。</p>
 */
@Schema(description = "智伴模型配置视图")
public record ModelConfigResponse(
        @Schema(description = "配置 ID") Long id,
        @Schema(description = "租户 ID（0=系统级默认）") Long tenantId,
        @Schema(description = "提供方标识") String provider,
        @Schema(description = "API Base URL") String baseUrl,
        @Schema(description = "API Key 掩码") String apiKeyMasked,
        @Schema(description = "是否已配置 API Key") boolean hasApiKey,
        @Schema(description = "模型名") String model,
        @Schema(description = "采样温度") Double temperature,
        @Schema(description = "单次生成上限") Integer maxTokens,
        @Schema(description = "是否默认配置") Boolean isDefault,
        @Schema(description = "配置来源：tenant=租户覆盖 / system=系统默认 / none=未配置") String source,
        @Schema(description = "是否已配置加密密钥（否则禁止保存 API Key）") boolean secretConfigured,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
