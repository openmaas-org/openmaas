/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * 新建会话请求。
 *
 * @param title 标题，可空（默认“新会话”）
 * @param model 模型名快照，可空
 */
@Schema(description = "新建智伴会话请求")
public record ConversationCreateRequest(
        @Schema(description = "标题", example = "关于 LoRA 超参")
        @Size(max = 200) String title,

        @Schema(description = "模型名快照，可空则用当前生效配置")
        @Size(max = 128) String model) {
}
