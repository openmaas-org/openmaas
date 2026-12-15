/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 提交一轮文本对话。 */
public record TurnRequest(
        @NotBlank @Size(max = 4000) String content,
        @Size(max = 64) String clientMsgId,
        @Size(max = 16) String language) {
}
