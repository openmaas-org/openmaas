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
 * 流水线模板创建/更新请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "流水线模板请求")
public record PipelineTemplateRequest(
        @Schema(description = "模板名称") @NotBlank @Size(max = 128) String name,
        @Schema(description = "路径类型") @NotBlank String pathType,
        @Schema(description = "模板键") String templateKey,
        @Schema(description = "模板配置") Map<String, Object> config,
        @Schema(description = "可见性：PRIVATE/TENANT") String visibility) {
}
