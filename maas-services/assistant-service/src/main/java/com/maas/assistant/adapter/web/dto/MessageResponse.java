/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import com.maas.assistant.app.port.ChatStreamSink;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 消息视图。
 */
@Schema(description = "智伴消息视图")
public record MessageResponse(
        @Schema(description = "消息 ID") Long id,
        @Schema(description = "会话 ID") Long conversationId,
        @Schema(description = "角色：user/assistant/system") String role,
        @Schema(description = "内容") String content,
        @Schema(description = "实际模型名") String model,
        @Schema(description = "提示 token 数") Integer promptTokens,
        @Schema(description = "生成 token 数") Integer completionTokens,
        @Schema(description = "调用耗时（毫秒）") Long latencyMs,
        @Schema(description = "是否成功") Boolean success,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "参考来源（知识库命中）") List<ChatStreamSink.Reference> references,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {
}
