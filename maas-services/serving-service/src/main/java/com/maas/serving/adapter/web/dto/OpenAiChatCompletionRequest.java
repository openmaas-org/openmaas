/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * OpenAI Chat Completions 请求体（第一版支持子集）。
 *
 * <p>分层：adapter/web。未知字段忽略，避免破坏标准客户端兼容性。</p>
 */
@Schema(description = "OpenAI Chat Completions 请求")
@JsonIgnoreProperties(ignoreUnknown = true)
public record OpenAiChatCompletionRequest(
        @Schema(description = "逻辑模型别名") @JsonProperty("model") String model,
        @Schema(description = "OpenAI messages 数组") @JsonProperty("messages") JsonNode messages,
        @Schema(description = "是否 SSE 流式") @JsonProperty("stream") Boolean stream,
        @Schema(description = "最大生成 token")
        @JsonProperty("max_tokens") @JsonAlias("max_completion_tokens") Integer maxTokens,
        @Schema(description = "温度") @JsonProperty("temperature") Double temperature,
        @Schema(description = "Top P") @JsonProperty("top_p") Double topP,
        @Schema(description = "随机种子") @JsonProperty("seed") Long seed,
        @Schema(description = "终端用户标识；路由别名无 session 时用于 sticky")
        @JsonProperty("user") String user) {
}
