/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.dto;

import java.util.List;

/**
 * 基模更新命令（app 层，仅描述性字段；null 表示不修改）。
 *
 * @param name                显示名
 * @param family              模型家族
 * @param provider            提供方
 * @param licenseType         许可证类型
 * @param licenseCommercialOk 是否允许商用
 * @param contextLength       上下文长度
 * @param numLayers           Transformer 层数（估算用）
 * @param numKvHeads          KV 注意力头数（估算用）
 * @param headDim             注意力头维度（估算用）
 * @param hiddenSize          隐藏层维度（估算用）
 * @param chatTemplate        对话模板
 * @param tags                标签
 * @param description         描述
 */
public record BaseModelUpdateCmd(
        String name,
        String family,
        String provider,
        String parameterScale,
        Long parameterCount,
        String licenseType,
        Boolean licenseCommercialOk,
        Integer contextLength,
        Integer numLayers,
        Integer numKvHeads,
        Integer headDim,
        Integer hiddenSize,
        String tokenizer,
        String modality,
        String taskType,
        String chatTemplate,
        List<String> tags,
        String description) {
}
