/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * OpenAI `/v1/models/{model}` 单个模型响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "OpenAI 模型对象")
public record OpenAiModelResponse(
        @Schema(description = "模型别名") String id,
        @Schema(description = "对象类型") String object,
        @Schema(description = "创建时间（epoch 秒）") long created,
        @Schema(description = "归属") @JsonProperty("owned_by") String ownedBy) {
}
