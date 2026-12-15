/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 基模估算元数据（P2：供显存/内存估算使用）。
 *
 * <p>分层：adapter/web。跨服务（node-service）据此计算模型资源需求。</p>
 */
@Schema(description = "基模估算元数据")
public record BaseModelMetaResponse(
        @Schema(description = "基模 ID") Long id,
        @Schema(description = "显示名") String name,
        @Schema(description = "精确参数量") Long parameterCount,
        @Schema(description = "上下文长度") Integer contextLength,
        @Schema(description = "Transformer 层数") Integer numLayers,
        @Schema(description = "KV 注意力头数") Integer numKvHeads,
        @Schema(description = "注意力头维度") Integer headDim,
        @Schema(description = "隐藏层维度") Integer hiddenSize,
        @Schema(description = "量化格式") String quantFormat,
        @Schema(description = "权重格式") String weightFormat,
        @Schema(description = "模型体积（字节）") Long sizeBytes) {
}
