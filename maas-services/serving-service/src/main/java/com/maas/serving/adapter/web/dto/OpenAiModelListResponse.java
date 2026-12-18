/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * OpenAI `/v1/models` 响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "OpenAI 模型列表")
public record OpenAiModelListResponse(
        @Schema(description = "对象类型") String object,
        @Schema(description = "模型列表") List<OpenAiModelObject> data) {

    /** 构造标准列表响应。 */
    public static OpenAiModelListResponse of(List<OpenAiModelObject> data) {
        return new OpenAiModelListResponse("list", data);
    }

    /** 单个模型对象。 */
    public record OpenAiModelObject(
            @Schema(description = "模型别名") String id,
            @Schema(description = "对象类型") String object,
            @Schema(description = "创建时间（epoch 秒）") long created,
            @Schema(description = "归属") @JsonProperty("owned_by") String ownedBy) {
    }
}
