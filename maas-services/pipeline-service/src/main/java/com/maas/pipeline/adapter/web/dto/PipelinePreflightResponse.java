/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 预检结果响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "流水线预检结果")
public record PipelinePreflightResponse(
        @Schema(description = "快照 ID") Long snapshotId,
        @Schema(description = "结论：PASS/WARN/BLOCK") String status,
        @Schema(description = "规则版本") String policyVersion,
        @Schema(description = "检查项") List<Map<String, Object>> checks,
        @Schema(description = "计划节点 ID") String plannedNodeId,
        @Schema(description = "计划节点名称") String plannedNodeName,
        @Schema(description = "计划训练镜像") String plannedImage,
        @Schema(description = "镜像来源") String plannedImageSource,
        @Schema(description = "预检时间") OffsetDateTime checkedAt) {
}
