/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 数据集注册请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "数据集注册请求")
public record DatasetCreateRequest(
        @Schema(description = "稳定 slug，不能包含版本号", example = "internal-training-sft-finance-zh",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,

        @Schema(description = "人类可读名称，可空", example = "金融 SFT 训练集") @Size(max = 128) String displayName,

        @Schema(description = "任务类型: sft/dpo/pretrain/rm", example = "sft") @Size(max = 16) String taskType,
        @Schema(description = "模态: text/image/multi", example = "text") @Size(max = 16) String modality,
        @Schema(description = "文件格式: jsonl/csv/parquet", example = "jsonl") @Size(max = 16) String format,
        @Schema(description = "字段 schema（JSON 字符串）", example = "{\"instruction\":\"string\",\"output\":\"string\"}")
        String schemaJson,
        @Schema(description = "数据版本号，为空默认 1", example = "1") @Positive Integer version,
        @Schema(description = "LabelStudio 项目 ID，可空") Long labelStudioProjectId,
        @Schema(description = "标注状态: none/annotating/completed", example = "none") @Size(max = 16) String annotationStatus,
        @Schema(description = "来源: huggingface/modelscope/local/oss（历史兼容 upload/import/labelstudio），默认 upload", example = "huggingface") @Size(max = 16) String origin,
        @Schema(description = "来源仓库 ID（HF/ModelScope，org/name），来源为外部时填写", example = "dair-ai/emotion") @Size(max = 256) String sourceRepoId,
        @Schema(description = "描述") String description,
        @Schema(description = "数据用途: training/calibration/golden/fidelity/regression/safety/test-fixture")
        @Size(max = 24) String purpose,
        @Schema(description = "泄漏分组；同组禁止跨校准/金标/训练切分") @Size(max = 128) String leakageGroup,
        @Schema(description = "访问级别: public/internal；为空按名称前缀推断")
        @Size(max = 24) String visibility,
        @Schema(description = "许可 JSON") String licenseJson,
        @Schema(description = "标签列表") java.util.List<String> tags) {
}
