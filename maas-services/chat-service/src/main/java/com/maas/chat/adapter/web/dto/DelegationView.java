/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;

/** AI 托管授权视图。 */
public record DelegationView(
        Long id,
        String status,
        String mode,
        int maxTurns,
        int usedTurns,
        OffsetDateTime expiresAt,
        OffsetDateTime startedAt,
        OffsetDateTime endedAt,
        String lastError,
        String endReason,
        Long startSeq,
        Long endSeq,
        String conversationKind,
        boolean mine) {
}
