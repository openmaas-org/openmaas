/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 更新草稿运行请求。
 *
 * <p>分层：adapter/web。</p>
 *
 * @param name 名称
 */
@Schema(description = "更新流水线运行")
public record PipelineRunUpdateRequest(
        @Schema(description = "名称") @NotBlank @Size(max = 128) String name) {
}
