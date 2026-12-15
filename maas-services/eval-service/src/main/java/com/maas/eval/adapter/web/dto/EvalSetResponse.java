/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 金标集响应。 */
@Schema(description = "金标集详情")
public record EvalSetResponse(
        @Schema(description = "ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "编码") String code,
        @Schema(description = "名称") String name,
        @Schema(description = "任务类型") String taskType,
        @Schema(description = "版本") Integer version,
        @Schema(description = "样本数") Integer rowCount,
        @Schema(description = "平台数据集 ID") Long datasetId,
        @Schema(description = "存储地址") String storageUri,
        @Schema(description = "校验和") String checksum,
        @Schema(description = "状态") String status,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
