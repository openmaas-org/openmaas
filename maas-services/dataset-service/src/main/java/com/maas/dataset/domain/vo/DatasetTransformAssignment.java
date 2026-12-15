/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集派生处理任务下发规格（WS TASK_ASSIGN.spec 的领域表示）。
 *
 * @param taskId         任务 ID
 * @param datasetId      数据集 ID
 * @param sourceVersion  源版本号
 * @param storagePrefix  源前缀 s3://bucket/prefix/
 * @param outputPrefix   派生前缀 s3://bucket/prefix/
 * @param opsJson        操作列表 JSON（数组）
 * @param timeoutSeconds 超时秒数
 */
public record DatasetTransformAssignment(String taskId, Long datasetId, Integer sourceVersion,
                                         String storagePrefix, String outputPrefix,
                                         String opsJson, int timeoutSeconds) {
}
