/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;

/** AI 代写草稿视图。 */
public record DraftView(
        Long id,
        String content,
        String style,
        String status,
        OffsetDateTime expiresAt) {
}
