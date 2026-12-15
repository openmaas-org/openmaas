/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.port;

import com.maas.dataset.domain.vo.DatasetIndexAssignment;

/** 数据集检索索引指令端口（出站）。 */
public interface DatasetIndexCommandPort {
    boolean isIndexerOnline(long tenantId);
    void assignIndexTask(DatasetIndexAssignment assignment);
    void cancelTask(String taskId, String reason);
}
