/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 会话视图。
 */
@Schema(description = "智伴会话视图")
public record ConversationResponse(
        @Schema(description = "会话 ID") Long id,
        @Schema(description = "租户 ID") Long tenantId,
        @Schema(description = "标题") String title,
        @Schema(description = "模型名快照") String model,
        @Schema(description = "消息条数") Integer msgCount,
        @Schema(description = "最后消息时间") OffsetDateTime lastMessageAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {
}
