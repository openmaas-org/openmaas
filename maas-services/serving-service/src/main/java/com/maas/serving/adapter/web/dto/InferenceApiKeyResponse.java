/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.entity.InferenceApiKey;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 租户级推理 API Key 响应。
 *
 * <p>分层：adapter/web。明文只在创建/轮换响应中返回一次。</p>
 */
@Schema(description = "租户级推理 API Key")
public record InferenceApiKeyResponse(
        @Schema(description = "Key ID") Long id,
        @Schema(description = "名称/用途") String name,
        @Schema(description = "Key 展示前缀") String keyPrefix,
        @Schema(description = "允许的模型别名；空=全部") List<String> allowedModels,
        @Schema(description = "过期时间") OffsetDateTime expiresAt,
        @Schema(description = "撤销时间") OffsetDateTime revokedAt,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt,
        @Schema(description = "一次性返回的明文 Key（仅创建/轮换）") String apiKeyOnce) {

    /** 从领域对象与已解析模型范围转换。 */
    public static InferenceApiKeyResponse from(InferenceApiKey key, List<String> allowedModels,
                                                String apiKeyOnce) {
        return new InferenceApiKeyResponse(key.getId(), key.getName(), key.getKeyPrefix(),
                allowedModels, key.getExpiresAt(), key.getRevokedAt(), key.getCreatedAt(),
                key.getUpdatedAt(), apiKeyOnce);
    }
}
