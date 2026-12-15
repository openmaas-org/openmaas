/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 质量报告导入请求。
 *
 * <p>分层：adapter/web。payload 为不可变快照；sourceUri 指向事实源。</p>
 */
@Schema(description = "质量报告导入请求")
public record QualityReportImportRequest(
        @Schema(description = "范围：artifact/job/global") @NotBlank String scopeType,
        @Schema(description = "范围 ID；global 可空") Long scopeId,
        @Schema(description = "报告类型：overview/golden/judge/gate") @NotBlank String reportType,
        @Schema(description = "门禁 profile，如 D-029") String profileRef,
        @Schema(description = "报告结论状态") String status,
        @Schema(description = "payload schema 版本") @NotBlank String schemaVersion,
        @Schema(description = "源报告 URI") String sourceUri,
        @Schema(description = "payload SHA-256；空则后端计算") String checksum,
        @Schema(description = "金标评测集 ID") Long evalSetId,
        @Schema(description = "金标数据集 checksum") String datasetChecksum,
        @Schema(description = "金标发布/冻结版本") String goldenReleaseVersion,
        @Schema(description = "校准数据集 ID") Long calibrationDatasetId,
        @Schema(description = "校准数据集 checksum") String calibrationChecksum,
        @Schema(description = "报告快照") @NotNull JsonNode payload) {
}
