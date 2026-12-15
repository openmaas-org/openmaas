/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 金标集注册请求。 */
@Schema(description = "金标集注册请求")
public record EvalSetCreateRequest(
        @Schema(description = "编码", example = "finance-qa", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 64) String code,
        @Schema(description = "名称", example = "金融问答金标集", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,
        @Schema(description = "任务类型: sft/dpo/qa") @Size(max = 16) String taskType,
        @Schema(description = "版本号，默认 1") @Positive Integer version,
        @Schema(description = "样本数") Integer rowCount,
        @Schema(description = "平台数据集 ID，可空") Long datasetId,
        @Schema(description = "JSONL 的 s3 地址；绑定 datasetId 时可空", example = "s3://maas-datasets/evals/finance.jsonl")
        @Size(max = 512) String storageUri,
        @Schema(description = "sha256 校验和") @Size(max = 64) String checksum) {
}
