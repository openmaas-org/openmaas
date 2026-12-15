/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.repository;

import com.maas.dataset.domain.entity.DatasetAsset;

import java.util.Optional;

/** 逻辑数据资产仓储端口。 */
public interface DatasetAssetRepository {

    /** 按租户与稳定 name 查询。 */
    Optional<DatasetAsset> findByName(String name);

    /** 保存逻辑资产。 */
    DatasetAsset save(DatasetAsset asset);

    /** 更新逻辑资产。 */
    void update(DatasetAsset asset);
}
