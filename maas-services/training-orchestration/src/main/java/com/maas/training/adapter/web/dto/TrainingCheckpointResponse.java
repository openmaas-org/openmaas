/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 训练检查点响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "训练检查点")
public record TrainingCheckpointResponse(
        @Schema(description = "step") int step,
        @Schema(description = "MinIO 路径") String path,
        @Schema(description = "体积（字节）") long sizeBytes,
        @Schema(description = "文件数") int fileCount,
        @Schema(description = "最后保存时间") OffsetDateTime lastModified,
        @Schema(description = "保存时设备") String device,
        @Schema(description = "epoch") Double epoch,
        @Schema(description = "完整性校验和 sha256") String sha256,
        @Schema(description = "来源: runtime|scan") String source,
        @Schema(description = "存储中是否已不存在（保留审计）") boolean stale,
        @Schema(description = "检查点文件（来自 manifest）") java.util.List<String> files,
        @Schema(description = "检查点类型: hf-trainer/custom-state/weights-only") String checkpointKind,
        @Schema(description = "训练状态格式版本") Integer stateFormatVersion,
        @Schema(description = "是否含优化器状态") Boolean hasOptimizer,
        @Schema(description = "是否含调度器状态") Boolean hasScheduler,
        @Schema(description = "是否含 AMP scaler") Boolean hasScaler,
        @Schema(description = "优化器状态体积（字节）") Long optimizerBytes,
        @Schema(description = "续训模式: full/weights") String resumeMode,
        @Schema(description = "策略名") String stateStrategy) {
}
