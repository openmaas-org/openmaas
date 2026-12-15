/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.vo;

/**
 * 训练任务下发规格（领域值对象）。
 *
 * <p>分层：domain。app 层构造，adapter/ws 转换为 WS {@code TASK_ASSIGN.trainSpec}。</p>
 *
 * @param taskId         任务 ID（字符串，等价 WS taskId）
 * @param baseModelUri   基模 MinIO 地址
 * @param datasetUri     数据集 MinIO 地址
 * @param method         训练方法
 * @param hyperparamsJson 超参 JSON 字符串，可空
 * @param outputUri      产物输出前缀（MinIO）
 * @param gpuCount       GPU 卡数，可空
 * @param variantKey     基座模型变体 key，可空（ADR-0014）
 * @param valDatasetUri  验证集 MinIO 地址，可空
 * @param testDatasetUri 测试集 MinIO 地址，可空
 * @param outputName     输出产物名，可空
 * @param outputPath     输出尾部子路径，可空
 */
public record TrainingTaskAssignment(
        String taskId,
        String baseModelUri,
        String datasetUri,
        String method,
        String hyperparamsJson,
        String outputUri,
        Integer gpuCount,
        String variantKey,
        String valDatasetUri,
        String testDatasetUri,
        String outputName,
        String outputPath) {
}
