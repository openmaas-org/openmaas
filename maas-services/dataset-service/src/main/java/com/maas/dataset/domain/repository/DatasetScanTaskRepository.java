/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.repository;

import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.vo.DatasetScanStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 数据集收尾扫描任务仓储端口。 */
public interface DatasetScanTaskRepository {

    Optional<DatasetScanTask> findById(Long id);

    /** 某数据集某版本进行中（pending/running）任务。 */
    Optional<DatasetScanTask> findActive(Long datasetId, Integer datasetVersion);

    /** 某数据集最近任务。 */
    Optional<DatasetScanTask> findLatestByDataset(Long datasetId);

    List<DatasetScanTask> findByStatus(DatasetScanStatus status);

    DatasetScanTask save(DatasetScanTask task);

    void update(DatasetScanTask task);

    int casUpdate(Long id, String expectedWire, int expectedVersion, Map<String, Object> sets);

    List<DatasetScanTask> listRunningStartedBefore(OffsetDateTime cutoff, int limit);

    List<DatasetScanTask> listFailedFinishedBefore(OffsetDateTime cutoff, int limit);

    /** 终态且创建时间早于阈值（保留清理）。 */
    List<DatasetScanTask> listTerminalBefore(OffsetDateTime cutoff, int limit);

    /** 逻辑删除（保留清理）。 */
    int logicDeleteByIds(List<Long> ids);
}
