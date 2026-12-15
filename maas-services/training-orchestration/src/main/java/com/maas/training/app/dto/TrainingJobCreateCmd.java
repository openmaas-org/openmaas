/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.dto;

import com.maas.training.domain.vo.TrainingMethod;

import java.util.Map;

/**
 * 训练任务创建命令（app 层）。
 *
 * @param name         任务名
 * @param baseModelId  基模 ID（逻辑引用）
 * @param datasetId    数据集 ID（逻辑引用）
 * @param method       训练方法
 * @param hyperparams  超参
 * @param priority     优先级
 * @param resourcePool 资源池
 * @param gpuType      GPU 型号
 * @param nodeId       指定计算节点（可空）
 * @param gpuCount     GPU 卡数
 * @param nodeCount    节点数
 * @param trainerId    训练配方 ID（可空）
 * @param maxRetries   最大重试次数（可空，取默认）
 * @param autoRetry    是否自动重试（可空，默认 true）
 * @param heartbeatSeconds 作业级静默超时覆盖（可空）
 * @param trainSplit 训练 split（可空）
 * @param validationSplit 验证 split（可空）
 * @param testSplit 测试 split（可空）
 */
public record TrainingJobCreateCmd(
        String name,
        Long baseModelId,
        Long datasetId,
        TrainingMethod method,
        Map<String, Object> hyperparams,
        Integer priority,
        String nodeId,
        String imageOverride,
        String resourcePool,
        String gpuType,
        Integer gpuCount,
        String backend,
        Integer nodeCount,
        String trainerId,
        Integer maxRetries,
        Boolean autoRetry,
        Integer heartbeatSeconds,
        String resumeFrom,
        String description,
        java.util.List<String> tags,
        String baseModelVariant,
        Long validationDatasetId,
        Long testDatasetId,
        Long trainSubsetId,
        Long validationSubsetId,
        Long testSubsetId,
        String outputName,
        String outputPath,
        String trainSplit,
        String validationSplit,
        String testSplit) {
}
