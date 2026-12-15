/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import java.util.List;

/**
 * 规约智伴请求。
 *
 * @param action      generate|fix|explain
 * @param requirement 自然语言需求（generate）
 * @param spec        当前规约（fix/explain）
 * @param errors      校验错误（fix）
 * @param locale      语言
 */
public record SpecAssistRequest(String action, String requirement, String spec, List<String> errors, String locale) {
}
