/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 流水线触发器响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "流水线触发器")
public record PipelineTriggerResponse(
        @Schema(description = "ID") Long id,
        @Schema(description = "名称") String name,
        @Schema(description = "类型") String triggerType,
        @Schema(description = "Cron 表达式") String cronExpr,
        @Schema(description = "Webhook 令牌") String webhookToken,
        @Schema(description = "引用的流水线定义 ID") Long pipelineId,
        @Schema(description = "运行配置快照 JSON") String configJson,
        @Schema(description = "是否启用") Boolean enabled,
        @Schema(description = "下一次触发时间") OffsetDateTime nextRunAt,
        @Schema(description = "最近触发时间") OffsetDateTime lastRunAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "当前实例可用的完整 Webhook 地址") String webhookUrl) {
}
