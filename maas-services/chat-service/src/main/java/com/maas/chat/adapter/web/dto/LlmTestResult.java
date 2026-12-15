/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

/** LLM 连通性测试结果。 */
public record LlmTestResult(boolean ok, long latencyMs, String message) {
}
