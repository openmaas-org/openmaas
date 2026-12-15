/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

/** 消息译文视图。 */
public record MessageTranslationView(
        String targetLanguage,
        String content,
        String status,
        String engine,
        String errorMessage) {
}
