/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 基模基本信息更新请求。
 *
 * <p>分层：adapter/web。仅更新描述性字段，来源/存储/状态不可通过本接口修改；字段为 null 表示不修改。</p>
 */
@Schema(description = "基模基本信息更新请求")
public record BaseModelUpdateRequest(
        @Schema(description = "显示名") @Size(max = 128) String name,
        @Schema(description = "模型家族") @Size(max = 32) String family,
        @Schema(description = "提供方") @Size(max = 64) String provider,
        @Schema(description = "参数档位") @Size(max = 16) String parameterScale,
        @Schema(description = "精确参数量") @Positive Long parameterCount,
        @Schema(description = "许可证类型") @Size(max = 32) String licenseType,
        @Schema(description = "是否允许商用") Boolean licenseCommercialOk,
        @Schema(description = "上下文长度（tokens）") @Positive Integer contextLength,
        @Schema(description = "Transformer 层数（估算用）") @Positive Integer numLayers,
        @Schema(description = "KV 注意力头数（估算用）") @Positive Integer numKvHeads,
        @Schema(description = "注意力头维度（估算用）") @Positive Integer headDim,
        @Schema(description = "隐藏层维度（估算用）") @Positive Integer hiddenSize,
        @Schema(description = "tokenizer 标识") @Size(max = 64) String tokenizer,
        @Schema(description = "模态: text/image/audio/video/multimodal") @Size(max = 16) String modality,
        @Schema(description = "任务类型") @Size(max = 48) String taskType,
        @Schema(description = "对话模板原文（Jinja）") String chatTemplate,
        @Schema(description = "标签列表") List<@Size(max = 128) String> tags,
        @Schema(description = "描述") String description) {
}
