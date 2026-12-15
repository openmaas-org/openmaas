/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 作业事件（stdout JSON Lines 单行）摄入请求（P3）。
 *
 * <p>字段与 docs/protocol/runtime/job-event.schema.json 对齐；由 node-agent 解析作业容器 stdout 后上报。</p>
 */
@Schema(description = "作业事件")
public record JobEventRequest(
        @Schema(description = "事件类型: progress/log/result/error") String type,
        @Schema(description = "阶段（progress）") String phase,
        @Schema(description = "进度 0-100（progress）") Integer progress,
        @Schema(description = "当前步（progress）") Long step,
        @Schema(description = "总步数（progress）") Long totalSteps,
        @Schema(description = "指标（progress/result）") JsonNode metrics,
        @Schema(description = "预计剩余秒（progress）") Long etaSeconds,
        @Schema(description = "级别（log）") String level,
        @Schema(description = "信息（log/error）") String message,
        @Schema(description = "序号（log）") Long seq,
        @Schema(description = "终态（result）") String status,
        @Schema(description = "产出位置（result）") String outputUri,
        @Schema(description = "校验和（result）") String checksum,
        @Schema(description = "产出大小（result）") Long sizeBytes,
        @Schema(description = "耗时毫秒（result）") Long durationMs,
        @Schema(description = "是否 dry-run（result）") Boolean dryRun,
        @Schema(description = "错误码（error，字符串整数）") String code) {
}
