/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;
import java.util.Map;

/** 训练配方清单项（trainers.yaml，供前端动态渲染）。分层：adapter/web。 */
@Schema(description = "训练配方")
public record TrainerRecipeResponse(
        @Schema(description = "配方 ID") String id,
        @Schema(description = "显示名") String displayName,
        @Schema(description = "框架") String framework,
        @Schema(description = "支持的方法") List<String> methods,
        @Schema(description = "并行策略") List<String> parallelism,
        @Schema(description = "精度") List<String> precision,
        @Schema(description = "支持级别") Map<String, Object> supportLevel,
        @Schema(description = "各厂商镜像（vendor→image）") Map<String, String> images,
        @Schema(description = "已知限制") List<String> knownLimits,
        @Schema(description = "说明") String notes,
        @Schema(description = "可调超参 schema（键→声明：type/min/max/enum/default/group/advanced/visibleWhen）")
        Map<String, Object> hyperparams,
        @Schema(description = "能力聚合（methods/accelerators/modelFormats/dataFormats/backends/parallelism/precision/control）")
        Map<String, Object> capabilities) {
}
