/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Model Card 响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "Model Card")
public record ModelCardResponse(
        @Schema(description = "Model Card JSON 字符串") String modelCardJson,
        @Schema(description = "字段是否完整") boolean complete,
        @Schema(description = "缺失/非法项") List<String> blockers) {
}
