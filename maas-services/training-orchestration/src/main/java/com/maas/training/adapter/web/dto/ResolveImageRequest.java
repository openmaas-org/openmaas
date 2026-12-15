/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 运行时镜像解析请求（创建预览）。分层：adapter/web。 */
@Schema(description = "镜像解析请求")
public record ResolveImageRequest(
        @Schema(description = "配方 ID（可空）") String trainerId,
        @Schema(description = "训练方法（可空，按方法映射）") String method,
        @Schema(description = "指定节点 ID（可空，按节点 vendor 解析）") String nodeId,
        @Schema(description = "目标架构（amd64/arm64，可空；用于按架构校验镜像）") String arch) {
}
