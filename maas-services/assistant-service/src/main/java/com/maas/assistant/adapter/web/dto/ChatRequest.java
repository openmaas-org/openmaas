/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 发送消息请求。
 *
 * @param content 用户输入
 * @param page    当前页面标识（P1 上下文），可空
 * @param context 页面上下文 JSON（P1 上下文），可空
 * @param locale  界面语言（BCP-47，用于知识库检索回退），可空
 */
@Schema(description = "智伴发送消息请求")
public record ChatRequest(
        @Schema(description = "用户输入", example = "LoRA 学习率建议怎么设？")
        @NotBlank @Size(max = 8000) String content,

        @Schema(description = "当前页面标识", example = "training-create")
        @Size(max = 64) String page,

        @Schema(description = "页面上下文 JSON（结构化事实摘要）")
        JsonNode context,

        @Schema(description = "界面语言", example = "zh-CN")
        @Size(max = 16) String locale) {
}
