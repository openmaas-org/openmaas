/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.port;

/**
 * 大模型调用参数（OpenAI 兼容）。
 *
 * @param baseUrl     API Base URL（不含 /chat/completions）
 * @param apiKey      API Key 明文（仅内存传递，不落库/不返回）
 * @param model       模型名
 * @param temperature 采样温度
 * @param maxTokens   单次生成上限
 */
public record LlmOptions(String baseUrl, String apiKey, String model,
                         Double temperature, Integer maxTokens) {
}
