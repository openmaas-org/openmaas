/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 制品阶段晋级请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "制品阶段晋级请求")
public record ArtifactPromoteRequest(
        @Schema(description = "目标阶段: STAGING/PROD", example = "STAGING", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 16) String stage) {
}
