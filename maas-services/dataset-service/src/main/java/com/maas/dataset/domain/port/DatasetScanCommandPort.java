/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.port;

import com.maas.dataset.domain.vo.DatasetScanAssignment;

/** 数据集扫描指令端口（出站）：向在线 dataset-scanner 下发/取消任务。 */
public interface DatasetScanCommandPort {

    /** 是否有在线扫描器。 */
    boolean isScannerOnline(long tenantId);

    /** 下发扫描任务。 */
    void assignDatasetScanTask(DatasetScanAssignment assignment);

    /** 取消任务（广播到在线扫描器）。 */
    void cancelTask(String taskId, String reason);
}
