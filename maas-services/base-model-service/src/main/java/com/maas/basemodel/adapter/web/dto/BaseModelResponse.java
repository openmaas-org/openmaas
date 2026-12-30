/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.maas.basemodel.domain.vo.AssetSummary;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 基模响应。
 *
 * <p>分层：adapter/web。含最近一次拉取任务摘要，前端据此展示“下载中/失败”，无需再查任务接口。</p>
 */
@Schema(description = "基模详情")
public record BaseModelResponse(
        @Schema(description = "基模 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "显示名") String name,
        @Schema(description = "模型家族") String family,
        @Schema(description = "提供方") String provider,
        @Schema(description = "参数档位") String parameterScale,
        @Schema(description = "精确参数量") Long parameterCount,
        @Schema(description = "许可证类型") String licenseType,
        @Schema(description = "是否允许商用") Boolean licenseCommercialOk,
        @Schema(description = "上下文长度") Integer contextLength,
        @Schema(description = "Transformer 层数（估算用）") Integer numLayers,
        @Schema(description = "KV 注意力头数（估算用）") Integer numKvHeads,
        @Schema(description = "注意力头维度（估算用）") Integer headDim,
        @Schema(description = "隐藏层维度（估算用）") Integer hiddenSize,
        @Schema(description = "tokenizer 标识") String tokenizer,
        @Schema(description = "对话模板") String chatTemplate,
        @Schema(description = "量化格式") String quantFormat,
        @Schema(description = "量化位宽") String quantBits,
        @Schema(description = "权重格式") String weightFormat,
        @Schema(description = "对象存储（Silo，MinIO 兼容）存储前缀") String modelUri,
        @Schema(description = "模型体积（字节）") Long sizeBytes,
        @Schema(description = "整体 checksum（sha256）") String checksum,
        @Schema(description = "来源") String source,
        @Schema(description = "HF 仓库 ID") String sourceRepoId,
        @Schema(description = "HF 版本") String sourceRevision,
        @Schema(description = "HF 镜像记录值") String mirrorEndpoint,
        @Schema(description = "标签列表") List<String> tags,
        @Schema(description = "状态: registered/available/offline/deprecated") String status,
        @Schema(description = "描述") String description,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt,
        @Schema(description = "最近一次拉取任务摘要") LatestPullTask latestPullTask,
        @Schema(description = "变体资产汇总（可调度/待确认/阻止/隔离）") AssetSummary assetSummary,
        @Schema(description = "模态: text/image/audio/video/multimodal") String modality,
        @Schema(description = "任务类型（HF pipeline_tag）") String taskType,
        @Schema(description = "是否需要多模态 processor（图像/音频处理器）") Boolean requiresProcessor,
        @Schema(description = "变体文件大小下限（字节，含组件）") Long variantSizeMin,
        @Schema(description = "变体文件大小上限（字节，含组件）") Long variantSizeMax) {

    /**
     * 最近拉取任务摘要。
     *
     * @param taskId       任务 ID
     * @param status       状态
     * @param progress     进度 0-100
     * @param errorMessage 失败原因
     * @param finishedAt   结束时间
     */
    @Schema(description = "最近拉取任务摘要")
    public record LatestPullTask(
            @Schema(description = "任务 ID") Long taskId,
            @Schema(description = "状态: pending/running/succeeded/failed/cancelled") String status,
            @Schema(description = "进度 0-100") Integer progress,
            @Schema(description = "已下载字节") Long downloadedBytes,
            @Schema(description = "总字节") Long totalBytes,
            @Schema(description = "复用字节（已存在/续传）") Long reusedBytes,
            @Schema(description = "已完成文件数") Integer completedFiles,
            @Schema(description = "总文件数") Integer totalFiles,
            @Schema(description = "开始时间") OffsetDateTime startedAt,
            @Schema(description = "失败原因") String errorMessage,
            @Schema(description = "结束时间") OffsetDateTime finishedAt,
            @Schema(description = "自动重试次数") Integer retryCount) {
    }
}
