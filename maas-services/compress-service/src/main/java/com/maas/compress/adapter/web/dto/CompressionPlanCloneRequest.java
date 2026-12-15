/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** 复制压缩方案请求。 */
@Schema(description = "复制压缩方案请求")
public record CompressionPlanCloneRequest(
        @Schema(description = "新方案名；默认原方案名-copy") @Size(max = 128) String name,
        @Schema(description = "覆盖源基模") Long sourceModelId,
        @Schema(description = "覆盖源制品") Long sourceArtifactId,
        @Schema(description = "覆盖校准集") Long calibrationDatasetId) {
}
