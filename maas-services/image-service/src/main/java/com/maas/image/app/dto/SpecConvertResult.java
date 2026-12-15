/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.dto;

import java.util.List;

/**
 * 规约文本转换结果（JSON↔YAML + 校验）。
 *
 * @param valid    是否通过校验
 * @param json     规范 JSON（解析失败为 null）
 * @param yaml     YAML 文本（解析失败为 null）
 * @param errors   错误
 * @param warnings 警告
 */
public record SpecConvertResult(boolean valid, String json, String yaml, List<String> errors, List<String> warnings) {
}
