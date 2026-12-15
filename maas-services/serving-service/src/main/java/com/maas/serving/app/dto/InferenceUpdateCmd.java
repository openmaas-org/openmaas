/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.dto;

/**
 * 推理实例更新命令（app 层，字段可空 = 不修改）。
 *
 * @param name           实例名
 * @param baseModelId    基模 ID（仅校验，变更报错）
 * @param artifactId     LoRA 制品 ID（仅校验，变更报错）
 * @param engine         后端 wire 值
 * @param precision      推理精度
 * @param device         设备
 * @param maxLoras       最大并发 LoRA 数
 * @param maxLoraRank    最大 LoRA rank
 * @param deploymentType 部署方式
 * @param replicas       副本数
 * @param gpuCount       GPU 卡数
 * @param configJson     推理参数 JSON
 */
public record InferenceUpdateCmd(
        String name,
        Long baseModelId,
        Long artifactId,
        String engine,
        String precision,
        String device,
        Integer maxLoras,
        Integer maxLoraRank,
        String deploymentType,
        Integer replicas,
        Integer gpuCount,
        String configJson) {
}
