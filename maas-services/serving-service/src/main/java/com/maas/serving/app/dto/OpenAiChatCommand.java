/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.dto;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * OpenAI 兼容对话命令（app 层输入）。
 *
 * <p>分层：app/dto。由 adapter 层将 OpenAI 请求映射为本命令。</p>
 */
public record OpenAiChatCommand(
        String model,
        JsonNode messages,
        Boolean stream,
        Integer maxTokens,
        Double temperature,
        Double topP,
        Long seed,
        String user) {
}
