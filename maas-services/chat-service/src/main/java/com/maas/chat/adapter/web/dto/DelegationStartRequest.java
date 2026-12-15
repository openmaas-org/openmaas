/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** 开启 AI 托管请求。 */
public record DelegationStartRequest(
        @Min(5) @Max(240) Integer durationMinutes,
        @Min(1) @Max(20) Integer maxTurns) {
}
