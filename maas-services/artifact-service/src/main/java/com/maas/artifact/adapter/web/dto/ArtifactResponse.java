/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 制品响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "制品详情")
public record ArtifactResponse(
        @Schema(description = "制品 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "制品名") String name,
        @Schema(description = "类型") String artifactType,
        @Schema(description = "来源类型") String sourceType,
        @Schema(description = "来源任务 ID") Long sourceJobId,
        @Schema(description = "基模 ID") Long baseModelId,
        @Schema(description = "父制品 ID") Long parentArtifactId,
        @Schema(description = "存储地址") String storageUri,
        @Schema(description = "格式") String format,
        @Schema(description = "体积（字节）") Long sizeBytes,
        @Schema(description = "校验和") String checksum,
        @Schema(description = "来源指纹") String sourceHash,
        @Schema(description = "阶段") String stage,
        @Schema(description = "评测摘要") String evalSummaryJson,
        @Schema(description = "指标 JSON") String metricsJson,
        @Schema(description = "运行模式") String mode,
        @Schema(description = "精度") String precision,
        @Schema(description = "产物文件清单 JSON 数组") String filesJson,
        @Schema(description = "状态") String status,
        @Schema(description = "描述") String description,
        @Schema(description = "Model Card JSON") String modelCardJson,
        @Schema(description = "Model Card 是否完整") boolean modelCardComplete,
        @Schema(description = "是否满足发布门禁") boolean releaseReady,
        @Schema(description = "发布门禁阻断项") java.util.List<String> releaseBlockers,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
