/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.dto;

import java.util.List;

/**
 * 基模注册命令（app 层）。
 *
 * @param name                 显示名
 * @param family               模型家族
 * @param provider             提供方
 * @param parameterScale       参数档位
 * @param parameterCount       精确参数量
 * @param licenseType          许可证类型
 * @param licenseCommercialOk  是否允许商用
 * @param contextLength        上下文长度
 * @param numLayers            Transformer 层数（估算用）
 * @param numKvHeads           KV 注意力头数（估算用）
 * @param headDim              注意力头维度（估算用）
 * @param hiddenSize           隐藏层维度（估算用）
 * @param tokenizer            tokenizer 标识
 * @param chatTemplate         对话模板
 * @param quantFormat          量化格式
 * @param weightFormat         权重格式
 * @param source               来源
 * @param sourceRepoId         HF 仓库 ID
 * @param sourceRevision       HF 版本
 * @param mirrorEndpoint       镜像地址
 * @param modality             模态
 * @param taskType             任务类型（HF pipeline_tag）
 * @param tags                 标签
 * @param description          描述
 */
public record BaseModelCreateCmd(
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
        String chatTemplate,
        String quantFormat,
        String quantBits,
        String weightFormat,
        String source,
        String sourceRepoId,
        String sourceRevision,
        String mirrorEndpoint,
        String modality,
        String taskType,
        List<String> tags,
        String description,
        Long sizeBytes) {
}
