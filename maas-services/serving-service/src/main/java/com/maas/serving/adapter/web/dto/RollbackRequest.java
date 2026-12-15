/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * 推理端点版本回滚请求。
 *
 * @param artifactId 目标 artifact 版本 ID
 */
@Schema(description = "推理端点版本回滚请求")
public record RollbackRequest(
        @Schema(description = "目标制品 ID", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull Long artifactId) {
}
