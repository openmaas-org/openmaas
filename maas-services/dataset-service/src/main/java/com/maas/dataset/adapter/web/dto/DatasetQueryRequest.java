/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 数据集分页查询请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "数据集分页查询条件")
public record DatasetQueryRequest(
        @Schema(description = "页码，从 1 开始", defaultValue = "1") @Min(1) Integer page,
        @Schema(description = "每页条数", defaultValue = "20") @Min(1) @Max(200) Integer size,
        @Schema(description = "名称关键字（模糊）") String keyword,
        @Schema(description = "任务类型: sft/dpo/pretrain/rm") String taskType,
        @Schema(description = "数据用途: training/calibration/golden/fidelity/regression/safety/test-fixture") String purpose,
        @Schema(description = "状态: created/uploading/validating/available/invalid/archived") String status,
        @Schema(description = "数据类型/模态: text/multimodal/audio/image/tabular/other") String modality,
        @Schema(description = "来源: huggingface/modelscope/local/oss/http/sftp 等") String origin,
        @Schema(description = "文件格式: jsonl/csv/parquet") String format,
        @Schema(description = "大小下限（字节）") Long minSizeBytes,
        @Schema(description = "大小上限（字节）") Long maxSizeBytes,
        @Schema(description = "样本行数下限") Long minRowCount,
        @Schema(description = "样本行数上限") Long maxRowCount,
        @Schema(description = "仅最新版本（聚合视图）") Boolean latestOnly) {
}
