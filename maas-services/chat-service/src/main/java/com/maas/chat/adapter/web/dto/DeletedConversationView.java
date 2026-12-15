/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;

/** 最近删除的机器人会话。 */
public record DeletedConversationView(
        Long id,
        String title,
        Integer msgCount,
        OffsetDateTime deletedAt) {
}
