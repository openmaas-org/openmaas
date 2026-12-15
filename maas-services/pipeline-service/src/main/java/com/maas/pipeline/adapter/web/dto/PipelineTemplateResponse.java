/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 流水线模板响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "流水线模板")
public record PipelineTemplateResponse(
        @Schema(description = "ID") Long id,
        @Schema(description = "名称") String name,
        @Schema(description = "路径类型") String pathType,
        @Schema(description = "模板键") String templateKey,
        @Schema(description = "配置 JSON") String configJson,
        @Schema(description = "可见性") String visibility,
        @Schema(description = "版本号") Integer version,
        @Schema(description = "创建人") Long createdBy,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
