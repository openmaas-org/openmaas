/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.repository;

import com.maas.dataset.domain.entity.DatasetTransformTask;
import com.maas.dataset.domain.vo.DatasetTransformStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 数据集派生处理任务仓储端口。 */
public interface DatasetTransformTaskRepository {

    Optional<DatasetTransformTask> findById(Long id);

    Optional<DatasetTransformTask> findActive(Long datasetId, Integer sourceVersion);

    Optional<DatasetTransformTask> findLatestByDataset(Long datasetId);

    java.util.List<DatasetTransformTask> listByDataset(Long datasetId);

    List<DatasetTransformTask> findByStatus(DatasetTransformStatus status);

    DatasetTransformTask save(DatasetTransformTask task);

    void update(DatasetTransformTask task);

    int casUpdate(Long id, String expectedWire, int expectedVersion, Map<String, Object> sets);
}
