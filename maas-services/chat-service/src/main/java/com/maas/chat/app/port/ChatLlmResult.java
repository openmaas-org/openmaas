/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

/** LLM 调用结果摘要。 */
public record ChatLlmResult(int promptTokens, int completionTokens, long latencyMs, String model) {
}
