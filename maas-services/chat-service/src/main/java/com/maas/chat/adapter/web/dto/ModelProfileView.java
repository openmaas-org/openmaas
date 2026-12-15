/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** external LLM 配置视图（不返回 Key 明文）。 */
public record ModelProfileView(
        Long id,
        String name,
        String provider,
        String baseUrl,
        String model,
        boolean hasApiKey,
        BigDecimal temperature,
        Integer maxTokens,
        boolean isDefault,
        OffsetDateTime updatedAt) {
}
