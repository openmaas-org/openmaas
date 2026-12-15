/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集分页查询条件（领域值对象）。
 *
 * @param keyword  名称关键字（模糊），可空
 * @param taskType 任务类型，可空
 * @param purpose  数据用途，可空
 * @param status   状态，可空
 * @param modality 数据类型/模态，可空
 * @param origin   来源，可空
 * @param format   文件格式，可空
 * @param latestOnly 仅最新版本
 */
public record DatasetQuery(String keyword, TaskType taskType, DatasetPurpose purpose, DatasetStatus status,
                           String modality, String origin, String format,
                           Long minSizeBytes, Long maxSizeBytes, Long minRowCount, Long maxRowCount,
                           boolean latestOnly) {
}
