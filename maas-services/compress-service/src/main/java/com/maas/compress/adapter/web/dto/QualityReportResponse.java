/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 质量报告响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "质量报告快照")
public record QualityReportResponse(
        @Schema(description = "报告 ID") Long id,
        @Schema(description = "范围：artifact/job/global") String scopeType,
        @Schema(description = "范围 ID") Long scopeId,
        @Schema(description = "报告类型") String reportType,
        @Schema(description = "门禁 profile") String profileRef,
        @Schema(description = "结论状态") String status,
        @Schema(description = "schema 版本") String schemaVersion,
        @Schema(description = "源报告 URI") String sourceUri,
        @Schema(description = "payload SHA-256") String checksum,
        @Schema(description = "金标评测集 ID") Long evalSetId,
        @Schema(description = "金标数据集 checksum") String datasetChecksum,
        @Schema(description = "金标发布/冻结版本") String goldenReleaseVersion,
        @Schema(description = "校准数据集 ID") Long calibrationDatasetId,
        @Schema(description = "校准数据集 checksum") String calibrationChecksum,
        @Schema(description = "旧报告未绑定标记") boolean legacyUnlinked,
        @Schema(description = "报告快照") JsonNode payload,
        @Schema(description = "导入人") String importedBy,
        @Schema(description = "导入时间") OffsetDateTime importedAt) {
}
