/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.dto;

import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.DatasetStatus;
import com.maas.dataset.domain.vo.TaskType;

/**
 * 数据集分页查询（app 层）。
 *
 * @param page     页码，1-based
 * @param size     每页条数
 * @param keyword  名称关键字
 * @param taskType 任务类型
 * @param purpose  数据用途
 * @param status   状态
 * @param modality 数据类型/模态
 * @param origin   来源
 * @param format   文件格式
 * @param latestOnly 仅最新版本
 */
public record DatasetPageQuery(long page, long size, String keyword,
                               TaskType taskType, DatasetPurpose purpose, DatasetStatus status,
                               String modality, String origin, String format,
                               Long minSizeBytes, Long maxSizeBytes, Long minRowCount, Long maxRowCount,
                               boolean latestOnly) {
}
