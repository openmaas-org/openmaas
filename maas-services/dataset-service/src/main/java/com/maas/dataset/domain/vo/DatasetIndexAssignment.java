/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集检索索引任务下发规格。
 *
 * @param taskId         任务 ID
 * @param datasetId      数据集 ID
 * @param sourceVersion  源版本号
 * @param storagePrefix  源前缀
 * @param outputPrefix   索引输出前缀
 * @param timeoutSeconds 超时秒数
 */
public record DatasetIndexAssignment(String taskId, Long datasetId, Integer sourceVersion,
                                     String storagePrefix, String outputPrefix, int timeoutSeconds) {
}
