/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.port;

/**
 * 对话消息（发往大模型）。
 *
 * @param role    角色：system/user/assistant
 * @param content 内容
 */
public record LlmMessage(String role, String content) {
}
