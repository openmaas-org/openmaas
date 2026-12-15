/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

/** 真人文本消息已提交（事务提交后触发托管）。 */
public record HumanMessageCreated(long tenantId, long conversationId, long messageId,
                                  long senderParticipantId) {
}
