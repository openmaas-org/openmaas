/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 训练作业日志响应。分层：adapter/web。 */
@Schema(description = "训练作业日志")
public record TrainingJobLogResponse(
        @Schema(description = "时间") OffsetDateTime time,
        @Schema(description = "级别") String level,
        @Schema(description = "内容") String message) {
}
