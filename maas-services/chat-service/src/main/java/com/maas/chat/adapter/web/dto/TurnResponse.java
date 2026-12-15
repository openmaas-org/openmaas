/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

/** 提交 turn 的 202 响应。 */
public record TurnResponse(
        Long turnId,
        Long userMessageId,
        Long assistantMessageId) {
}
