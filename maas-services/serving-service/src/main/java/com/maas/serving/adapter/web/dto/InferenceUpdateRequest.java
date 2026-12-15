/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 推理实例更新请求（PATCH，全字段可空，仅更新非空项）。
 *
 * <p>分层：adapter/web。baseModelId/artifactId 仅用于校验（传入即视为变更 → 400）。</p>
 */
@Schema(description = "推理实例更新请求")
public record InferenceUpdateRequest(
        @Schema(description = "实例名") @Size(max = 128) String name,
        @Schema(description = "基模 ID（不可修改，传入不同值将报错）") Long baseModelId,
        @Schema(description = "LoRA 制品 ID（不可修改，传入不同值将报错）") Long artifactId,
        @Schema(description = "后端: vllm/llama-cpp/ollama（其他值仅用于历史数据展示）") @Size(max = 16) String engine,
        @Schema(description = "推理精度: bf16/fp16/fp32") @Size(max = 16) String precision,
        @Schema(description = "设备: auto/rocm/cuda/cpu/dry-run") @Size(max = 16) String device,
        @Schema(description = "vLLM 最大并发 LoRA 数") @Positive Integer maxLoras,
        @Schema(description = "vLLM 最大 LoRA rank") @Positive Integer maxLoraRank,
        @Schema(description = "部署方式: process/docker/k8s") @Size(max = 16) String deploymentType,
        @Schema(description = "副本数") @Positive Integer replicas,
        @Schema(description = "GPU 卡数") @Positive Integer gpuCount,
        @Schema(description = "推理参数 JSON（max_tokens/temperature/top_p/gpu_memory_util/max_model_len）")
        String configJson) {
}
