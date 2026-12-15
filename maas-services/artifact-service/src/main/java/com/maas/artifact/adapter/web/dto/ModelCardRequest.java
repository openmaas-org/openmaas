/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Model Card 保存请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "Model Card 保存请求")
public record ModelCardRequest(
        @Schema(description = "Model Card v1 JSON 字符串", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank String modelCardJson) {
}
