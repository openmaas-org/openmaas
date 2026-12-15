/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/**
 * 基模分页查询条件（领域值对象）。
 *
 * @param keyword             名称关键字（模糊），可空
 * @param family              模型家族，可空
 * @param status              状态，可空
 * @param source              来源（hf/modelscope），可空
 * @param licenseCommercialOk 是否仅可商用，可空
 * @param modality            模态（text/image/audio/video/multimodal），可空
 * @param taskType            任务类型（HF pipeline_tag），可空
 * @param parameterScale      参数档位，可空
 * @param weightFormat        权重格式，可空
 */
public record BaseModelQuery(
        String keyword,
        String family,
        ModelStatus status,
        String source,
        Boolean licenseCommercialOk,
        String modality,
        String taskType,
        String parameterScale,
        String weightFormat,
        Long minVariantSize,
        Long maxVariantSize,
        String taskCategory) {
}
