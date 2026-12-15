/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** 角色人设/回复规则更新请求。 */
public record RolePersonaRequest(
        @Size(max = 4000) String systemPrompt,
        @Min(60) @Max(1200) Integer maxReplyChars,
        Boolean allowTables,
        @Size(max = 8000) String roleSpec,
        @Size(max = 8000) String languagePolicy) {
}
