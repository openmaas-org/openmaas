/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

/** 机器人文本回复已完成（事务提交后触发 BOT 托管）。 */
public record BotReplyCompleted(long tenantId, long conversationId, long assistantMessageId) {
}
