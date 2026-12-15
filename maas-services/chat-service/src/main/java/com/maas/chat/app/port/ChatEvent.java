/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

import java.time.OffsetDateTime;

/** 对话 SSE 事件（durable 带 eventId/seq；ephemeral 为空）。 */
public record ChatEvent(
        String eventId,
        Long seq,
        String type,
        Long conversationId,
        Long turnId,
        Long messageId,
        String stage,
        OffsetDateTime at,
        Object data) {
}
