/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 推理实例创建请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "推理实例创建请求")
public record InferenceCreateRequest(
        @Schema(description = "实例名", example = "finance-qa-v1", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,

        @Schema(description = "制品 ID（LoRA），可空=仅基模端点", example = "2103000000000001")
        Long artifactId,

        @Schema(description = "基模 ID（artifact 为空时必填；非空时须与制品 baseModelId 一致）", example = "2103000000000002")
        Long baseModelId,

        @Schema(description = "后端: vllm/llama-cpp/ollama（其他值仅用于历史数据展示）", example = "vllm") @Size(max = 16) String engine,
        @Schema(description = "推理精度: bf16/fp16/fp32", example = "fp32") @Size(max = 16) String precision,
        @Schema(description = "设备: auto/rocm/cuda/cpu/dry-run", example = "auto") @Size(max = 16) String device,
        @Schema(description = "vLLM 最大并发 LoRA 数", example = "1") @Positive Integer maxLoras,
        @Schema(description = "vLLM 最大 LoRA rank", example = "16") @Positive Integer maxLoraRank,
        @Schema(description = "平台内 LoRA 名称（请求 model 字段），可空则按制品名生成", example = "finance-qa-lora") @Size(max = 128) String loraName,
        @Schema(description = "部署方式: process/docker/k8s", example = "process") @Size(max = 16) String deploymentType,
        @Schema(description = "副本数", example = "1") @Positive Integer replicas,
        @Schema(description = "GPU 型号", example = "AMD-AI-395") @Size(max = 32) String gpuType,
        @Schema(description = "GPU 卡数", example = "1") @Positive Integer gpuCount,
        @Schema(description = "推理参数 JSON") String configJson) {
}
