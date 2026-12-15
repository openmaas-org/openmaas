/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.dto;

import java.util.List;

/**
 * 规约校验结果（app）。
 *
 * @param valid   是否通过（无错误）
 * @param errors  错误
 * @param warnings 警告
 */
public record SpecValidationResult(boolean valid, List<String> errors, List<String> warnings) {
}
