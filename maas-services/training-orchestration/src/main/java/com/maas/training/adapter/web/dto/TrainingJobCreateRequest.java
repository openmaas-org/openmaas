/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 训练任务创建请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "训练任务创建请求")
public record TrainingJobCreateRequest(
        @Schema(description = "任务名，不能为空", example = "finance-qa-lora", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,

        @Schema(description = "基模 ID", example = "1912000000000001", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull Long baseModelId,

        @Schema(description = "数据集 ID；设置 trainSplit 时作为训练版本 ID", example = "2103000000000001", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull Long datasetId,

        @Schema(description = "训练方法: lora/qlora/full/dpo/pretrain", example = "lora")
        @Size(max = 16) String method,

        @Schema(description = "超参", example = "{\"lr\":0.0002,\"epochs\":3,\"lora_rank\":8}")
        Map<String, Object> hyperparams,

        @Schema(description = "优先级，越大越高", example = "0") Integer priority,
        @Schema(description = "资源池") @Size(max = 64) String resourcePool,
        @Schema(description = "GPU 型号") @Size(max = 32) String gpuType,
        @Schema(description = "指定计算节点 ID（空=自动）") @Size(max = 64) String nodeId,
        @Schema(description = "覆盖容器镜像（空=按节点+配方自动解析）") @Size(max = 255) String imageOverride,
        @Schema(description = "GPU 卡数") @Positive Integer gpuCount,
        @Schema(description = "训练后端覆盖 auto/gpu/cpu/dry-run（空=按 gpuCount 推导：>0→auto，否则 cpu）")
        @Pattern(regexp = "auto|gpu|cpu|dry-run", message = "backend 必须为 auto/gpu/cpu/dry-run")
        String backend,
        @Schema(description = "节点数") @Positive Integer nodeCount,

        @Schema(description = "训练配方 ID（trainers.yaml），空则按 method 映射", example = "hf-peft-fsdp") @Size(max = 64) String trainerId,

        @Schema(description = "最大重试次数（默认取服务配置 3）") @Positive Integer maxRetries,

        @Schema(description = "是否自动重试（默认 true）") Boolean autoRetry,

        @Schema(description = "作业级静默超时覆盖（秒，60~86400）") @Positive Integer heartbeatSeconds,

        @Schema(description = "从检查点续跑（latest/s3 uri，可空）") @Size(max = 512) String resumeFrom,

        @Schema(description = "任务描述") @Size(max = 512) String description,

        @Schema(description = "任务标签（≤16 项，每项 ≤32）")
        @Size(max = 16) java.util.List<@Size(max = 32) String> tags,

        @Schema(description = "基座模型变体 key（空=默认/自动选可调度变体）") @Size(max = 128) String baseModelVariant,

        @Schema(description = "验证集数据集 ID（可空）") Long validationDatasetId,

        @Schema(description = "测试集数据集 ID（可空）") Long testDatasetId,

        @Schema(description = "训练集子集 ID（dataset_subset.id，可空=整份数据集）") Long trainSubsetId,

        @Schema(description = "验证集子集 ID（dataset_subset.id，可空）") Long validationSubsetId,

        @Schema(description = "测试集子集 ID（dataset_subset.id，可空）") Long testSubsetId,

        @Schema(description = "训练 split，默认 train") @Size(max = 16) String trainSplit,

        @Schema(description = "验证 split，可空") @Size(max = 16) String validationSplit,

        @Schema(description = "测试 split，可空") @Size(max = 16) String testSplit,

        @Schema(description = "输出产物名（空=服务端默认 {base}-finetune-{yyyyMMdd}）") @Size(max = 128) String outputName,

        @Schema(description = "输出尾部子路径（前缀系统固定，相对路径，禁 .. 与绝对路径）")
        @Size(max = 256) String outputPath) {
}
