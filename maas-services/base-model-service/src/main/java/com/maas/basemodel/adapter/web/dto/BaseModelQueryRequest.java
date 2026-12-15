/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 基模分页查询请求。
 *
 * <p>分层：adapter/web。页码从 1 开始。</p>
 */
@Schema(description = "基模分页查询条件")
public record BaseModelQueryRequest(
        @Schema(description = "页码，从 1 开始", defaultValue = "1") @Min(1) Integer page,
        @Schema(description = "每页条数", defaultValue = "20") @Min(1) @Max(200) Integer size,
        @Schema(description = "名称关键字（模糊）") String keyword,
        @Schema(description = "模型家族") String family,
        @Schema(description = "状态: registered/available/offline/deprecated") String status,
        @Schema(description = "来源: hf/modelscope") String source,
        @Schema(description = "是否仅筛选可商用") Boolean licenseCommercialOk,
        @Schema(description = "模态: text/image/audio/video/multimodal") String modality,
        @Schema(description = "任务类型（HF pipeline_tag）") String taskType,
        @Schema(description = "参数档位，如 7B/13B") String parameterScale,
        @Schema(description = "权重格式: safetensors/gguf/bin") String weightFormat,
        @Schema(description = "任务大类: nlp/vision/audio/multimodal/other") String taskCategory,
        @Schema(description = "变体大小下限（字节）") Long minVariantSize,
        @Schema(description = "变体大小上限（字节）") Long maxVariantSize) {
}
