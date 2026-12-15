/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.dto;

import com.maas.basemodel.domain.vo.ModelStatus;

/**
 * 基模分页查询（app 层）。
 *
 * @param page                页码，1-based
 * @param size                每页条数
 * @param keyword             名称关键字
 * @param family              模型家族
 * @param status              状态
 * @param source              来源（hf/modelscope）
 * @param licenseCommercialOk 是否仅可商用
 * @param modality            模态
 * @param taskType            任务类型（HF pipeline_tag）
 * @param parameterScale      参数档位
 * @param weightFormat        权重格式
 */
public record BaseModelPageQuery(
        long page,
        long size,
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
