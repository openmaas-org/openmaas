/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 流水线日志响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "流水线日志")
public record PipelineLogResponse(
        @Schema(description = "序号") Long seq,
        @Schema(description = "阶段键") String stageKey,
        @Schema(description = "日志行") String line,
        @Schema(description = "时间") OffsetDateTime createdAt) {
}
