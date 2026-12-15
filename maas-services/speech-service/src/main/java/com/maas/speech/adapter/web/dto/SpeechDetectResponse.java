/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.adapter.web.dto;

/** ASR 语言探测结果。 */
public record SpeechDetectResponse(String language, Double probability, Double audioSeconds) {
}
