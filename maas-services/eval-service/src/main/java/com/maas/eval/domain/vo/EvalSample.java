/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.vo;

/**
 * 金标样本（领域值对象）。
 *
 * @param input    评测输入
 * @param expected 期望输出
 */
public record EvalSample(String input, String expected) {
}
