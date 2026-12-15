/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 拉取任务分页查询请求。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "拉取任务分页查询条件")
public record PullTaskQueryRequest(
        @Schema(description = "页码，从 1 开始", defaultValue = "1") @Min(1) Integer page,
        @Schema(description = "每页条数", defaultValue = "20") @Min(1) @Max(200) Integer size,
        @Schema(description = "任务状态: pending/running/succeeded/failed/cancelled") String status,
        @Schema(description = "关键字：任务 ID 或仓库 ID") String keyword,
        @Schema(description = "来源: hf/modelscope") String source) {
}
