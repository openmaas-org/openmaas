/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 组件日志视图。 */
@Schema(description = "组件日志视图")
public record ComponentLogResponse(
        @Schema(description = "日志行") List<String> lines,
        @Schema(description = "总数（检索时）") Integer total) {
}
