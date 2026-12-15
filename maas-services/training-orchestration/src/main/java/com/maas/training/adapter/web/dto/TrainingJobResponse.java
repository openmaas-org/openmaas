/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 训练任务响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "训练任务详情")
public record TrainingJobResponse(
        @Schema(description = "任务 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "任务名") String name,
        @Schema(description = "基模 ID") Long baseModelId,
        @Schema(description = "数据集 ID") Long datasetId,
        @Schema(description = "训练方法") String method,
        @Schema(description = "超参 JSON") String configJson,
        @Schema(description = "优先级") Integer priority,
        @Schema(description = "资源池") String resourcePool,
        @Schema(description = "GPU 型号") String gpuType,
        @Schema(description = "GPU 卡数") Integer gpuCount,
        @Schema(description = "节点数") Integer nodeCount,
        @Schema(description = "引擎任务 ID") String engineJobId,
        @Schema(description = "产物 ID") Long outputArtifactId,
        @Schema(description = "进度 0-100") Integer progress,
        @Schema(description = "指标 JSON") String metricsJson,
        @Schema(description = "运行模式: dry-run/cpu/rocm-gpu/cuda-gpu") String mode,
        @Schema(description = "是否容器化执行") Boolean containerized,
        @Schema(description = "训练配方 ID") String trainerId,
        @Schema(description = "指定计算节点") String targetNodeId,
        @Schema(description = "已重试次数") Integer retryCount,
        @Schema(description = "最大重试次数") Integer maxRetries,
        @Schema(description = "是否自动重试") Boolean autoRetry,
        @Schema(description = "检查点路径") String checkpointPath,
        @Schema(description = "作业级静默超时覆盖（秒）") Integer heartbeatSeconds,
        @Schema(description = "训练精度: bf16/fp16/fp32") String precision,
        @Schema(description = "训练后端覆盖: auto/gpu/cpu/dry-run") String backend,
        @Schema(description = "状态") String status,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "提交时间") OffsetDateTime submittedAt,
        @Schema(description = "开始时间") OffsetDateTime startedAt,
        @Schema(description = "结束时间") OffsetDateTime finishedAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt,
        @Schema(description = "任务描述") String description,
        @Schema(description = "任务标签") java.util.List<String> tags,
        @Schema(description = "基座模型变体 key") String baseModelVariant,
        @Schema(description = "验证集数据集 ID") Long validationDatasetId,
        @Schema(description = "测试集数据集 ID") Long testDatasetId,
        @Schema(description = "输出产物名") String outputName,
        @Schema(description = "输出尾部子路径") String outputPath,
        @Schema(description = "训练集子集 ID（dataset_subset.id，可空=整份）") Long trainSubsetId,
        @Schema(description = "验证集子集 ID（dataset_subset.id，可空）") Long validationSubsetId,
        @Schema(description = "测试集子集 ID（dataset_subset.id，可空）") Long testSubsetId,
        @Schema(description = "训练 split") String trainSplit,
        @Schema(description = "验证 split") String validationSplit,
        @Schema(description = "测试 split") String testSplit,
        @Schema(description = "运行时镜像（解析结果：镜像引用 + 来源可参考日志）") String runtimeImage) {
}
