/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.repository;

import com.maas.dataset.domain.entity.DatasetIndexTask;
import com.maas.dataset.domain.vo.DatasetIndexStatus;

import java.util.List;
import java.util.Optional;

/** 数据集检索索引任务仓储端口。 */
public interface DatasetIndexTaskRepository {
    Optional<DatasetIndexTask> findById(Long id);
    Optional<DatasetIndexTask> findActive(Long datasetId, Integer sourceVersion);
    Optional<DatasetIndexTask> findLatestByDataset(Long datasetId);
    List<DatasetIndexTask> findByStatus(DatasetIndexStatus status);
    DatasetIndexTask save(DatasetIndexTask task);
    void update(DatasetIndexTask task);
}
