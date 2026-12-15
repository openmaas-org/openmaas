/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集扫描任务下发规格（WS TASK_ASSIGN.spec 的领域表示）。
 *
 * @param taskId          任务 ID（字符串）
 * @param datasetId       数据集 ID
 * @param datasetVersion  数据集版本号
 * @param storagePrefix   扫描根前缀 s3://bucket/prefix/
 * @param timeoutSeconds  超时秒数
 */
public record DatasetScanAssignment(String taskId, Long datasetId, Integer datasetVersion,
                                    String storagePrefix, int timeoutSeconds) {
}
