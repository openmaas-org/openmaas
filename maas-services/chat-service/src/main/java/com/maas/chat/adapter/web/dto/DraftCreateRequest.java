/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** AI 代写草稿请求。 */
public record DraftCreateRequest(
        @NotBlank @Size(max = 1000) String intent,
        @Pattern(regexp = "CONCISE|FORMAL|CASUAL") String style) {
}
