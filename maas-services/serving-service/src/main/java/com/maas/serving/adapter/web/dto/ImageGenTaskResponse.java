/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.entity.ImageGenTaskSource;
import com.maas.serving.domain.entity.ImageGenTaskCondition;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 图像生成任务响应。
 *
 * <p>分层：adapter/web。列表返回 prompt 全文与摘要，不返回 negativePrompt；详情返回完整原文。</p>
 */
@Schema(description = "图像生成任务")
public record ImageGenTaskResponse(
        @Schema(description = "任务 ID") Long id,
        @Schema(description = "状态") String status,
        @Schema(description = "幂等键") String idempotencyKey,
        @Schema(description = "模型标识") String modelId,
        @Schema(description = "基模 ID") Long baseModelId,
        @Schema(description = "基模变体 ID") Long variantId,
        @Schema(description = "LoRA 制品 ID") Long adapterArtifactId,
        @Schema(description = "基模 s3:// 前缀") String baseModelUri,
        @Schema(description = "基模 digest") String baseDigest,
        @Schema(description = "adapter s3:// 前缀") String adapterUri,
        @Schema(description = "adapter digest") String adapterDigest,
        @Schema(description = "宽度") Integer width,
        @Schema(description = "高度") Integer height,
        @Schema(description = "步数") Integer steps,
        @Schema(description = "CFG") Double cfg,
        @Schema(description = "种子") Long seed,
        @Schema(description = "采样器") String scheduler,
        @Schema(description = "尝试次数") Integer attempts,
        @Schema(description = "最大尝试次数") Integer maxAttempts,
        @Schema(description = "worker 重启自动恢复次数") Integer recoveryCount,
        @Schema(description = "队列/执行优先级") Integer priority,
        @Schema(description = "worker ID") String workerId,
        @Schema(description = "错误码") String errorCode,
        @Schema(description = "错误信息") String errorMessage,
        @Schema(description = "输出桶") String outputBucket,
        @Schema(description = "输出对象 key") String outputKey,
        @Schema(description = "当前阶段进度 0-100") Integer progress,
        @Schema(description = "当前阶段") String phase,
        @Schema(description = "当前采样步") Integer currentStep,
        @Schema(description = "总采样步数") Integer totalSteps,
        @Schema(description = "预计剩余秒数") Integer etaSeconds,
        @Schema(description = "是否开启过程快照") Boolean snapshotEnabled,
        @Schema(description = "快照间隔步数") Integer snapshotIntervalSteps,
        @Schema(description = "快照数量上限") Integer snapshotMaxCount,
        @Schema(description = "过程快照数") Integer snapshotCount,
        @Schema(description = "最新过程快照 ID") Long latestSnapshotId,
        @Schema(description = "最新过程快照步数") Integer latestSnapshotStep,
        @Schema(description = "取消请求时间") OffsetDateTime cancelRequestedAt,
        @Schema(description = "软隐藏时间；非空表示已隐藏") OffsetDateTime hiddenAt,
        @Schema(description = "隐藏操作人") String hiddenBy,
        @Schema(description = "是否收藏/优质结果") Boolean favorite,
        @Schema(description = "重试来源任务 ID") Long retryOfTaskId,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "开始时间") OffsetDateTime startedAt,
        @Schema(description = "完成时间") OffsetDateTime finishedAt,
        @Schema(description = "正向提示词（仅详情）") String prompt,
        @Schema(description = "负向提示词（仅详情）") String negativePrompt,
        @Schema(description = "提示词摘要（列表）") String promptSummary,
        @Schema(description = "来源 URL") String sourceUrl,
        @Schema(description = "来源域名") String sourceDomain,
        @Schema(description = "来源标题") String sourceTitle,
        @Schema(description = "来源对照图状态") String comparisonStatus,
        @Schema(description = "是否有来源对照图") Boolean hasComparisonImage,
        @Schema(description = "来源对照图宽度") Integer comparisonWidth,
        @Schema(description = "来源对照图高度") Integer comparisonHeight,
        @Schema(description = "生成参考图状态") String generationReferenceStatus,
        @Schema(description = "是否有生成参考图") Boolean hasGenerationReference,
        @Schema(description = "生成参考图宽度") Integer generationReferenceWidth,
        @Schema(description = "生成参考图高度") Integer generationReferenceHeight) {

    /** 列表响应：不返回提示词原文。 */
    public static ImageGenTaskResponse from(ImageGenTask task) {
        return from(task, null);
    }

    /** 列表响应：带来源摘要。 */
    public static ImageGenTaskResponse from(ImageGenTask task, ImageGenTaskSource source) {
        return from(task, source, null);
    }

    /** 列表响应：带来源和生成参考图摘要。 */
    public static ImageGenTaskResponse from(ImageGenTask task, ImageGenTaskSource source,
                                            ImageGenTaskCondition condition) {
        return map(task, source, condition, task.getPrompt(), null, summarize(task.getPrompt()));
    }

    /** 详情响应：返回提示词原文。 */
    public static ImageGenTaskResponse detail(ImageGenTask task) {
        return detail(task, null);
    }

    /** 详情响应：返回提示词原文和来源。 */
    public static ImageGenTaskResponse detail(ImageGenTask task, ImageGenTaskSource source) {
        return detail(task, source, null);
    }

    /** 详情响应：带生成参考图。 */
    public static ImageGenTaskResponse detail(ImageGenTask task, ImageGenTaskSource source,
                                              ImageGenTaskCondition condition) {
        return map(task, source, condition, task.getPrompt(), task.getNegativePrompt(), null);
    }

    private static ImageGenTaskResponse map(ImageGenTask task, ImageGenTaskSource source,
                                            ImageGenTaskCondition condition, String prompt,
                                            String negativePrompt, String promptSummary) {
        return new ImageGenTaskResponse(
                task.getId(), task.getStatus() == null ? null : task.getStatus().wire(),
                task.getIdempotencyKey(), task.getModelId(), task.getBaseModelId(),
                task.getVariantId(), task.getAdapterArtifactId(), task.getBaseModelUri(),
                task.getBaseDigest(), task.getAdapterUri(), task.getAdapterDigest(),
                task.getWidth(), task.getHeight(), task.getSteps(),
                task.getCfg(), task.getSeed(), task.getScheduler(), task.getAttempts(),
                task.getMaxAttempts(), task.getRecoveryCount(), task.getPriority(), task.getWorkerId(),
                task.getErrorCode(), task.getErrorMessage(), task.getOutputBucket(),
                task.getOutputKey(), task.getProgress(), task.getPhase(),
                task.getCurrentStep(), task.getTotalSteps(), task.getEtaSeconds(),
                task.isSnapshotEnabled(), task.getSnapshotIntervalSteps(),
                task.getSnapshotMaxCount(), task.getSnapshotCount(), task.getLatestSnapshotId(),
                task.getLatestSnapshotStep(), task.getCancelRequestedAt(),
                task.getHiddenAt(), task.getHiddenBy(), task.isFavorite(), task.getRetryOfTaskId(),
                task.getCreatedAt(), task.getStartedAt(), task.getFinishedAt(),
                prompt, negativePrompt, promptSummary,
                source == null ? null : source.getSourceUrl(),
                source == null ? null : source.getSourceDomain(),
                source == null ? null : source.getSourceTitle(),
                source == null ? null : source.getComparisonStatus(),
                source != null && source.hasComparisonImage(),
                source == null ? null : source.getComparisonWidth(),
                source == null ? null : source.getComparisonHeight(),
                condition == null ? null : condition.getStatus(),
                condition != null && condition.isReady(),
                condition == null ? null : condition.getWidth(),
                condition == null ? null : condition.getHeight());
    }

    /** 列表提示词摘要：压缩空白并截断。 */
    private static String summarize(String prompt) {
        if (prompt == null) {
            return null;
        }
        String compact = prompt.replaceAll("\\s+", " ").trim();
        return compact.length() <= 120 ? compact : compact.substring(0, 120) + "…";
    }
}
