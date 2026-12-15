/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 流水线触发器创建请求。
 *
 * <p>分层：adapter/web。config 为创建运行请求字段（pathType/baseModelId/...）。</p>
 */
@Schema(description = "流水线触发器请求")
public record PipelineTriggerRequest(
        @Schema(description = "名称") @NotBlank @Size(max = 128) String name,
        @Schema(description = "类型：CRON/WEBHOOK") @NotBlank String type,
        @Schema(description = "Cron 表达式（CRON）") String cronExpr,
        @Schema(description = "引用的流水线定义 ID（pipeline_template.id）") Long pipelineId,
        @Schema(description = "运行创建配置（兼容旧版；新触发器应使用 pipelineId）") Map<String, Object> config) {
}
