/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 制品注册请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "制品注册请求")
public record ArtifactRegisterRequest(
        @Schema(description = "制品名", example = "finance-qa-lora", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,

        @Schema(description = "类型: adapter/fused/quantized/merged/base_copy", example = "adapter",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 16) String artifactType,

        @Schema(description = "来源类型: training/compression/import", example = "training",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 16) String sourceType,

        @Schema(description = "来源任务 ID", example = "2103000000000001") Long sourceJobId,
        @Schema(description = "基模 ID", example = "1912000000000001") Long baseModelId,
        @Schema(description = "父制品 ID") Long parentArtifactId,

        @Schema(description = "存储地址（S3，Silo/MinIO 兼容）", example = "s3://maas-artifacts/training/tenant-0/1/",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 512) String storageUri,

        @Schema(description = "格式: safetensors/gguf/bin/json", example = "safetensors") @Size(max = 16) String format,
        @Schema(description = "体积（字节）") Long sizeBytes,
        @Schema(description = "sha256 校验和") @Size(max = 64) String checksum,
        @Schema(description = "来源指纹") @Size(max = 64) String sourceHash,
        @Schema(description = "指标/超参 JSON") String metricsJson,
        @Schema(description = "运行模式: dry-run/cpu/rocm-gpu/cuda-gpu") @Size(max = 16) String mode,
        @Schema(description = "精度: bf16/fp16/fp32") @Size(max = 16) String precision,
        @Schema(description = "产物文件清单 JSON 数组") String filesJson,
        @Schema(description = "描述") String description) {
}
