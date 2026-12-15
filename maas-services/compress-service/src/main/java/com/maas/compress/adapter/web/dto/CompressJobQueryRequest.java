/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/** 压缩任务查询请求。 */
@Schema(description = "压缩任务查询条件")
public record CompressJobQueryRequest(
        @Schema(description = "页码（从 1 起）", example = "1") Integer page,
        @Schema(description = "每页大小", example = "20") Integer size,
        @Schema(description = "名称关键字") String keyword,
        @Schema(description = "方法: awq/gptq/prune/distill") String method,
        @Schema(description = "状态: pending/queued/running/succeeded/failed/cancelled") String status,
        @Schema(description = "创建日期起（含）") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
        @Schema(description = "创建日期止（含）") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo) {
}
