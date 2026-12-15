/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * 数据集更新请求。
 *
 * <p>分层：adapter/web。仅描述性字段；null 表示不修改。</p>
 */
@Schema(description = "数据集基本信息更新请求")
public record DatasetUpdateRequest(
        @Schema(description = "显示名称") @Size(max = 128) String displayName,
        @Schema(description = "描述") String description,
        @Schema(description = "任务类型: sft/dpo/pretrain/rm") @Size(max = 16) String taskType,
        @Schema(description = "模态: text/image/multi") @Size(max = 16) String modality,
        @Schema(description = "文件格式: jsonl/csv/parquet") @Size(max = 16) String format,
        @Schema(description = "字段 schema（JSON 字符串）") String schemaJson,
        @Schema(description = "数据用途: training/calibration/golden/fidelity/regression/safety/test-fixture")
        @Size(max = 24) String purpose,
        @Schema(description = "泄漏分组；同组禁止跨校准/金标/训练切分") @Size(max = 128) String leakageGroup,
        @Schema(description = "许可 JSON") String licenseJson,
        @Schema(description = "标签列表") java.util.List<String> tags,
        @Schema(description = "split 结构 JSON") String splitJson,
        @Schema(description = "溯源 JSON") String provenanceJson) {
}
