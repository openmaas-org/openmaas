/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

import java.math.BigDecimal;

/** LLM 调用参数。 */
public record ChatLlmOptions(
        String provider,
        String baseUrl,
        String apiKey,
        String model,
        BigDecimal temperature,
        Integer maxTokens) {
}
