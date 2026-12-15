/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 评测任务创建请求。 */
@Schema(description = "评测任务创建请求")
public record EvalTaskCreateRequest(
        @Schema(description = "任务名", example = "eval-finance-v1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,
        @Schema(description = "制品 ID", example = "2103000000000001", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull Long artifactId,
        @Schema(description = "推理实例 ID（在线评测 endpoint）", example = "2103600000000001",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull Long inferenceInstanceId,
        @Schema(description = "金标集 ID", example = "2103700000000001", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull Long evalSetId,
        @Schema(description = "评测类型: auto/human/ab/regression", example = "auto") @Size(max = 16) String evalType,
        @Schema(description = "打分方法: exact/contains", example = "exact") @Size(max = 16) String method,
        @Schema(description = "门禁阈值 0-1", example = "0.8") Double threshold) {
}
