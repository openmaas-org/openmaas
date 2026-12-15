/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.sse;

import java.time.OffsetDateTime;

/** SSE 事件信封（schemaVersion=1）。 */
public record ChatEventEnvelope(
        int schemaVersion,
        String eventId,
        Integer seq,
        String type,
        Long conversationId,
        Long turnId,
        Long messageId,
        Long mediaJobId,
        Long delegationId,
        String stage,
        OffsetDateTime at,
        Object data) {
}
