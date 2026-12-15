/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/** 组件升级请求。 */
@Schema(description = "组件升级请求")
public record ComponentUpgradeRequest(
        @Schema(description = "新镜像名") @NotBlank String image,
        @Schema(description = "新标签") @NotBlank String tag) {
}
