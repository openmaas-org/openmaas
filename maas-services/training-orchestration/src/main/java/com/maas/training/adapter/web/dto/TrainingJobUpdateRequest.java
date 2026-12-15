/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** 训练任务编辑请求（轻量字段任意非终态；调度字段仅未启动/暂停/失败；模型/数据/输出仅未派发）。分层：adapter/web。 */
@Schema(description = "训练任务编辑请求")
public record TrainingJobUpdateRequest(
        @Schema(description = "任务名") String name,
        @Schema(description = "优先级") Integer priority,
        @Schema(description = "资源池（调度）") String resourcePool,
        @Schema(description = "GPU 型号（调度）") String gpuType,
        @Schema(description = "GPU 卡数（调度）") Integer gpuCount,
        @Schema(description = "节点数（调度）") Integer nodeCount,
        @Schema(description = "训练配方 ID（调度）") String trainerId,
        @Schema(description = "训练方法（调度）") String method,
        @Schema(description = "超参（调度）") Map<String, Object> hyperparams,
        @Schema(description = "是否自动重试（调度）") Boolean autoRetry,
        @Schema(description = "最大重试次数（调度）") Integer maxRetries,
        @Schema(description = "静默超时覆盖秒（调度）") Integer heartbeatSeconds,
        @Schema(description = "从检查点续跑（调度，latest/s3 uri）") String resumeFrom,

        @Schema(description = "任务描述") String description,

        @Schema(description = "任务标签") java.util.List<String> tags,

        @Schema(description = "基座模型 ID（仅未派发）") Long baseModelId,

        @Schema(description = "训练数据集 ID（仅未派发）") Long datasetId,

        @Schema(description = "基座模型变体 key（仅未派发）") String baseModelVariant,

        @Schema(description = "验证集数据集 ID（仅未派发）") Long validationDatasetId,

        @Schema(description = "测试集数据集 ID（仅未派发）") Long testDatasetId,

        @Schema(description = "训练集子集 ID（dataset_subset.id，仅未派发，可空=整份）") Long trainSubsetId,

        @Schema(description = "验证集子集 ID（dataset_subset.id，仅未派发）") Long validationSubsetId,

        @Schema(description = "测试集子集 ID（dataset_subset.id，仅未派发）") Long testSubsetId,

        @Schema(description = "训练 split（仅未派发）") @Size(max = 16) String trainSplit,

        @Schema(description = "验证 split（仅未派发）") @Size(max = 16) String validationSplit,

        @Schema(description = "测试 split（仅未派发）") @Size(max = 16) String testSplit,

        @Schema(description = "输出产物名（仅未派发）") String outputName,

        @Schema(description = "输出尾部子路径（仅未派发）") String outputPath) {
}
