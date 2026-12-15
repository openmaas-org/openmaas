/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 制品分页查询请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "制品分页查询条件")
public record ArtifactQueryRequest(
        @Schema(description = "页码，从 1 开始", defaultValue = "1") @Min(1) Integer page,
        @Schema(description = "每页条数", defaultValue = "20") @Min(1) @Max(200) Integer size,
        @Schema(description = "名称关键字（模糊）") String keyword,
        @Schema(description = "类型: adapter/fused/quantized/merged/base_copy") String artifactType,
        @Schema(description = "阶段: DEV/STAGING/PROD") String stage,
        @Schema(description = "状态: registered/available/deprecated/deleted") String status,
        @Schema(description = "基模 ID（LoRA 关联过滤）") Long baseModelId,
        @Schema(description = "来源训练任务 ID（稳定关联过滤）") Long sourceJobId,
        @Schema(description = "治理缺失: eval/modelCard/any") String missing) {
}
