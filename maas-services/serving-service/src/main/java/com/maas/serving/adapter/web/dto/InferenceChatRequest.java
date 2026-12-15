/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 推理对话请求（转发到运行时 OpenAI 兼容接口）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "推理对话请求")
public record InferenceChatRequest(
        @Schema(description = "端点 ID；与 routeId 二选一")
        Long endpointId,

        @Schema(description = "推理路由 ID；与 endpointId 二选一")
        Long routeId,

        @Schema(description = "会话 ID；routeId 模式下用于 sticky 路由")
        String sessionId,

        @Schema(description = "模型名：base 模型 id 或 LoRA 名称；空=base")
        String model,

        @Schema(description = "OpenAI messages 数组")
        JsonNode messages,

        @Schema(description = "纯文本提示（无 messages 时使用）")
        String prompt,

        @Schema(description = "最大生成 token")
        Integer maxTokens,

        @Schema(description = "温度")
        Double temperature,

        @Schema(description = "Top P")
        Double topP,

        @Schema(description = "随机种子")
        Long seed,

        @Schema(description = "是否 SSE 流式返回", example = "false")
        Boolean stream) {
}
