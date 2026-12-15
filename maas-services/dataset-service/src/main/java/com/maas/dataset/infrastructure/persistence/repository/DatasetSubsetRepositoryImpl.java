/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.dataset.domain.entity.DatasetSubset;
import com.maas.dataset.domain.repository.DatasetSubsetRepository;
import com.maas.dataset.infrastructure.persistence.converter.DatasetSubsetConverter;
import com.maas.dataset.infrastructure.persistence.mapper.DatasetSubsetMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetSubsetPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 数据集子集仓储实现。 */
@Repository
public class DatasetSubsetRepositoryImpl implements DatasetSubsetRepository {

    private final DatasetSubsetMapper mapper;

    public DatasetSubsetRepositoryImpl(DatasetSubsetMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<DatasetSubset> findById(Long id) {
        return Optional.ofNullable(DatasetSubsetConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public List<DatasetSubset> list(Long datasetId, Integer datasetVersion) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetSubsetPO>()
                        .eq(DatasetSubsetPO::getDatasetId, datasetId)
                        .eq(DatasetSubsetPO::getDatasetVersion, datasetVersion)
                        .orderByAsc(DatasetSubsetPO::getName))
                .stream().map(DatasetSubsetConverter::toDomain).toList();
    }

    @Override
    public Optional<DatasetSubset> findByName(Long datasetId, Integer datasetVersion, String name) {
        List<DatasetSubsetPO> list = mapper.selectList(new LambdaQueryWrapper<DatasetSubsetPO>()
                .eq(DatasetSubsetPO::getDatasetId, datasetId)
                .eq(DatasetSubsetPO::getDatasetVersion, datasetVersion)
                .eq(DatasetSubsetPO::getName, name)
                .last("LIMIT 1"));
        return list.isEmpty() ? Optional.empty() : Optional.of(DatasetSubsetConverter.toDomain(list.get(0)));
    }

    @Override
    public DatasetSubset save(DatasetSubset subset) {
        DatasetSubsetPO po = DatasetSubsetConverter.toPO(subset);
        mapper.insert(po);
        return DatasetSubsetConverter.toDomain(po);
    }

    @Override
    public void update(DatasetSubset subset) {
        mapper.updateById(DatasetSubsetConverter.toPO(subset));
    }

    @Override
    public void delete(Long id) {
        mapper.deleteById(id);
    }
}
