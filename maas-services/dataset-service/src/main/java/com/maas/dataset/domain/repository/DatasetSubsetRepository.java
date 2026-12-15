/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.repository;

import com.maas.dataset.domain.entity.DatasetSubset;

import java.util.List;
import java.util.Optional;

/** 数据集子集仓储端口。 */
public interface DatasetSubsetRepository {

    Optional<DatasetSubset> findById(Long id);

    List<DatasetSubset> list(Long datasetId, Integer datasetVersion);

    Optional<DatasetSubset> findByName(Long datasetId, Integer datasetVersion, String name);

    DatasetSubset save(DatasetSubset subset);

    void update(DatasetSubset subset);

    void delete(Long id);
}
