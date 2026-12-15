/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.port;

/**
 * 大模型调用结果统计。
 *
 * @param promptTokens     提示 token 数
 * @param completionTokens 生成 token 数
 * @param latencyMs        调用耗时（毫秒）
 */
public record LlmResult(int promptTokens, int completionTokens, long latencyMs) {
}
