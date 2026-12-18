/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.entity.InferenceModelAlias;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 逻辑模型别名响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "逻辑模型别名")
public record InferenceModelAliasResponse(
        @Schema(description = "别名 ID") Long id,
        @Schema(description = "逻辑模型别名") String alias,
        @Schema(description = "目标类型") String targetType,
        @Schema(description = "目标 ID") Long targetId,
        @Schema(description = "说明") String description,
        @Schema(description = "是否启用") boolean enabled,
        @Schema(description = "创建人") String createdBy,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt) {

    /** 从领域对象转换。 */
    public static InferenceModelAliasResponse from(InferenceModelAlias alias) {
        return new InferenceModelAliasResponse(alias.getId(), alias.getAlias(),
                alias.getTargetType(), alias.getTargetId(), alias.getDescription(),
                alias.isEnabled(), alias.getCreatedBy(), alias.getCreatedAt(), alias.getUpdatedAt());
    }
}
