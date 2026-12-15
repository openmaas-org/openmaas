/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.vo.InferenceEndpointVersion;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 推理端点版本历史响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "推理端点版本历史")
public record InferenceVersionResponse(
        @Schema(description = "版本记录 ID") Long id,
        @Schema(description = "制品 ID，可空=仅基模") Long artifactId,
        @Schema(description = "基模 ID") Long baseModelId,
        @Schema(description = "推理引擎") String engine,
        @Schema(description = "LoRA 名称") String loraName,
        @Schema(description = "动作：create/rollback/load_lora/unload_lora") String action,
        @Schema(description = "操作人") String operator,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {

    /**
     * 领域对象 → 响应。
     *
     * @param version 领域对象
     * @return 响应
     */
    public static InferenceVersionResponse from(InferenceEndpointVersion version) {
        return new InferenceVersionResponse(
                version.id(), version.artifactId(), version.baseModelId(), version.engine(),
                version.loraName(), version.action(), version.operator(), version.createdAt());
    }
}
