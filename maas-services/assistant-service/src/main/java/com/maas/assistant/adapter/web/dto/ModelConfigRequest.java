/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 模型配置保存请求。
 *
 * <p>分层：adapter/web。apiKey 为明文；留空表示保留原密钥（首次保存必填）。</p>
 */
@Schema(description = "智伴模型配置保存请求")
public record ModelConfigRequest(
        @Schema(description = "提供方标识，可空则用默认 provider", example = "openai")
        @Size(max = 64) String provider,

        @Schema(description = "API Base URL", example = "https://api.deepseek.com/v1")
        @Size(max = 256) String baseUrl,

        @Schema(description = "API Key（明文；留空=保留原密钥）")
        @Size(max = 512) String apiKey,

        @Schema(description = "模型名", example = "deepseek-chat")
        @Size(max = 128) String model,

        @Schema(description = "采样温度 0~2", example = "0.7")
        @DecimalMin("0.0") @DecimalMax("2.0") Double temperature,

        @Schema(description = "单次生成上限", example = "2048")
        @Positive Integer maxTokens,

        @Schema(description = "是否默认配置", example = "true")
        Boolean isDefault) {
}
