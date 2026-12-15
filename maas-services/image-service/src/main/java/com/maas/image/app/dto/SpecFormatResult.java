/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.dto;

/**
 * 规约格式化结果。
 *
 * @param text   格式化后文本
 * @param format json|yaml
 */
public record SpecFormatResult(String text, String format) {
}
