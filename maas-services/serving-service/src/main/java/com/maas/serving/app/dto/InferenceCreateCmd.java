/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.dto;

import com.maas.serving.domain.vo.Engine;

/**
 * 推理实例创建命令（app 层）。
 *
 * @param name           实例名
 * @param artifactId     制品 ID（LoRA），可空=仅基模
 * @param baseModelId    基模 ID（artifact 为空时必填）
 * @param engine         后端（vllm/transformers/ollama/tgi）
 * @param precision      推理精度
 * @param device         设备
 * @param maxLoras       最大并发 LoRA 数
 * @param maxLoraRank    最大 LoRA rank
 * @param loraName       LoRA 名称
 * @param deploymentType 部署方式
 * @param replicas       副本数
 * @param gpuType        GPU 型号
 * @param gpuCount       GPU 卡数
 * @param configJson     推理参数 JSON
 */
public record InferenceCreateCmd(
        String name,
        Long artifactId,
        Long baseModelId,
        Engine engine,
        String precision,
        String device,
        Integer maxLoras,
        Integer maxLoraRank,
        String loraName,
        String deploymentType,
        Integer replicas,
        String gpuType,
        Integer gpuCount,
        String configJson) {
}
