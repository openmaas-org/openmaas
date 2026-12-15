/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.dataset.domain.entity.DatasetAsset;
import com.maas.dataset.domain.repository.DatasetAssetRepository;
import com.maas.dataset.infrastructure.persistence.converter.DatasetAssetConverter;
import com.maas.dataset.infrastructure.persistence.mapper.DatasetAssetMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetAssetPO;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** 逻辑数据资产仓储实现。 */
@Repository
public class DatasetAssetRepositoryImpl implements DatasetAssetRepository {

    private final DatasetAssetMapper mapper;

    public DatasetAssetRepositoryImpl(DatasetAssetMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<DatasetAsset> findByName(String name) {
        return Optional.ofNullable(mapper.selectOne(new LambdaQueryWrapper<DatasetAssetPO>()
                .eq(DatasetAssetPO::getName, name)))
                .map(DatasetAssetConverter::toDomain);
    }

    @Override
    public DatasetAsset save(DatasetAsset asset) {
        DatasetAssetPO po = DatasetAssetConverter.toPO(asset);
        mapper.insert(po);
        return DatasetAssetConverter.toDomain(po);
    }

    @Override
    public void update(DatasetAsset asset) {
        mapper.updateById(DatasetAssetConverter.toPO(asset));
    }
}
