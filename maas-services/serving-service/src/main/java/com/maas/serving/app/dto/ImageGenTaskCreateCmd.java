/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.dto;

/**
 * 创建图像生成任务命令（app 层）。
 *
 * <p>分层：app。租户由 TenantContext 提供，不放入请求体。</p>
 */
public record ImageGenTaskCreateCmd(
        String idempotencyKey,
        String modelId,
        Long baseModelId,
        Long variantId,
        Long adapterArtifactId,
        String baseModelUri,
        String baseDigest,
        String adapterUri,
        String adapterDigest,
        String prompt,
        String negativePrompt,
        Integer width,
        Integer height,
        Integer steps,
        Double cfg,
        Long seed,
        String scheduler,
        Integer priority,
        Boolean snapshotEnabled,
        Integer snapshotIntervalSteps,
        Integer snapshotMaxCount,
        String sourceUrl,
        Boolean sourceAutoFetch,
        String createdBy,
        String createdByName) {
}
