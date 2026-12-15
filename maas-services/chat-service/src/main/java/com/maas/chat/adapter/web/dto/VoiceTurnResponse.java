/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

/** 语音 turn 的 202 响应。 */
public record VoiceTurnResponse(
        Long turnId,
        Long userMessageId,
        Long assistantMessageId,
        String transcript,
        Long audioAttachmentId) {
}
