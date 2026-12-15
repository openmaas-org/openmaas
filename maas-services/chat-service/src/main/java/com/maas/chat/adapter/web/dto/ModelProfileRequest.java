/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** external LLM 配置创建/更新请求。 */
public record ModelProfileRequest(
        @NotBlank @Size(max = 64) String name,
        @NotBlank @Size(max = 512) String baseUrl,
        @NotBlank @Size(max = 128) String model,
        @Size(max = 512) String apiKey,
        @DecimalMin("0.0") @DecimalMax("2.0") BigDecimal temperature,
        @Min(1) @Max(8192) Integer maxTokens) {
}
