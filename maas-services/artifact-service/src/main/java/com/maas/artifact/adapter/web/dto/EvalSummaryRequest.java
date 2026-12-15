/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/** 回写评测摘要请求。 */
@Schema(description = "回写评测摘要请求")
public record EvalSummaryRequest(
        @Schema(description = "评测摘要 JSON", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank String evalSummaryJson) {
}
