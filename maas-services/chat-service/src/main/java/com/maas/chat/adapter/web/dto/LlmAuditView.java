/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;

/** LLM 配置审计视图。 */
public record LlmAuditView(
        Long id,
        String actor,
        String action,
        String detailJson,
        OffsetDateTime createdAt) {
}
