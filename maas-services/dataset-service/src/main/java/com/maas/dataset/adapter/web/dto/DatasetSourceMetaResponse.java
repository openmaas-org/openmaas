/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 外部数据集源站元数据（导入前自动填充）。 */
@Schema(description = "数据集源站元数据")
public record DatasetSourceMetaResponse(
        @Schema(description = "仓库 ID") String repoId,
        @Schema(description = "是否查询成功") boolean known,
        @Schema(description = "展示名称") String displayName,
        @Schema(description = "描述") String description,
        @Schema(description = "语言代码") String language,
        @Schema(description = "许可证") String license,
        @Schema(description = "标签") List<String> tags,
        @Schema(description = "数据类型") String modality,
        @Schema(description = "文件格式") List<String> formats,
        @Schema(description = "split 列表") List<String> splits,
        @Schema(description = "文件数") int fileCount,
        @Schema(description = "总字节") long totalBytes) {
}
