/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 文生图创建请求（ADR-0018）。
 *
 * <p>分层：adapter/web。幂等键由 Idempotency-Key 头传入。</p>
 */
@Schema(description = "文生图任务创建请求")
public record ImageGenerationRequest(
        @Schema(description = "模型标识") @NotBlank @Size(max = 128) String modelId,
        @Schema(description = "基模 ID（平台资产）") Long baseModelId,
        @Schema(description = "基模变体 ID（平台资产）") Long variantId,
        @Schema(description = "LoRA 制品 ID（平台资产，可空）") Long adapterArtifactId,
        @Schema(description = "基模 s3:// 前缀（提供 variantId 时可空，由 serving 解析）")
        @Size(max = 512) String baseModelUri,
        @Schema(description = "基模不可变 digest（提供 variantId 时可空）")
        @Size(max = 128) String baseDigest,
        @Schema(description = "LoRA/adapter s3:// 前缀（可空）") @Size(max = 512) String adapterUri,
        @Schema(description = "LoRA/adapter digest，可空") @Size(max = 128) String adapterDigest,
        @Schema(description = "正向提示词") @NotBlank @Size(max = 4000) String prompt,
        @Schema(description = "负向提示词") @Size(max = 4000) String negativePrompt,
        @Schema(description = "宽度") @Min(512) @Max(2048) Integer width,
        @Schema(description = "高度") @Min(512) @Max(2048) Integer height,
        @Schema(description = "推理步数") @Min(1) @Max(100) Integer steps,
        @Schema(description = "CFG scale") @DecimalMin("1.0") @DecimalMax("20.0") Double cfg,
        @Schema(description = "随机种子，可空") Long seed,
        @Schema(description = "采样器") @Size(max = 32) String scheduler,
        @Schema(description = "优先级，数值越大越优先") @Min(0) @Max(100) Integer priority,
        @Schema(description = "是否生成过程快照") Boolean snapshotEnabled,
        @Schema(description = "快照间隔步数；空=按总步数自动") @Min(1) @Max(50)
        Integer snapshotIntervalSteps,
        @Schema(description = "快照数量上限，默认 12") @Min(1) @Max(30)
        Integer snapshotMaxCount,
        @Schema(description = "来源网页/图片 URL，可空") @Size(max = 2048) String sourceUrl,
        @Schema(description = "是否自动抓取公开来源；有上传来源对照图时由前端传 false")
        Boolean sourceAutoFetch) {
}
