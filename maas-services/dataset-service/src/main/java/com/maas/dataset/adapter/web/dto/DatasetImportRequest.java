/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 数据集导入请求。 */
@Schema(description = "数据集导入请求")
public record DatasetImportRequest(
        @Schema(description = "来源，M0 仅 hf", example = "hf") @Size(max = 16) String source,
        @Schema(description = "HF 数据集仓库 ID", example = "tatsu-lab/alpaca") @Size(max = 256) String repoId,
        @Schema(description = "版本/分支", example = "main") @Size(max = 64) String revision,
        @Schema(description = "文件通配符，可空=全量") List<String> files) {
}
