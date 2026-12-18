/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 租户级推理 API Key 创建请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "租户级推理 API Key 创建请求")
public record InferenceApiKeyCreateRequest(
        @Schema(description = "Key 名称/用途") @NotBlank @Size(max = 128) String name,
        @Schema(description = "允许访问的逻辑模型别名；空=全部") List<String> allowedModels,
        @Schema(description = "过期时间；可空") OffsetDateTime expiresAt) {
}
