/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

/** 机器人会话用户消息已提交（用于识别手动接管）。 */
public record UserTurnCreated(long tenantId, long conversationId, long userMessageId,
                              long senderParticipantId) {
}
