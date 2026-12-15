/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.dataset.domain.entity.DatasetIndexTask;
import com.maas.dataset.domain.repository.DatasetIndexTaskRepository;
import com.maas.dataset.domain.vo.DatasetIndexStatus;
import com.maas.dataset.infrastructure.persistence.converter.DatasetIndexTaskConverter;
import com.maas.dataset.infrastructure.persistence.mapper.DatasetIndexTaskMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetIndexTaskPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 数据集检索索引任务仓储实现。 */
@Repository
public class DatasetIndexTaskRepositoryImpl implements DatasetIndexTaskRepository {

    private static final List<String> ACTIVE = List.of(
            DatasetIndexStatus.PENDING.wire(), DatasetIndexStatus.RUNNING.wire());

    private final DatasetIndexTaskMapper mapper;

    public DatasetIndexTaskRepositoryImpl(DatasetIndexTaskMapper mapper) { this.mapper = mapper; }

    @Override public Optional<DatasetIndexTask> findById(Long id) {
        return Optional.ofNullable(DatasetIndexTaskConverter.toDomain(mapper.selectById(id)));
    }

    @Override public Optional<DatasetIndexTask> findActive(Long datasetId, Integer sourceVersion) {
        List<DatasetIndexTaskPO> list = mapper.selectList(new LambdaQueryWrapper<DatasetIndexTaskPO>()
                .eq(DatasetIndexTaskPO::getDatasetId, datasetId)
                .eq(DatasetIndexTaskPO::getSourceVersion, sourceVersion)
                .in(DatasetIndexTaskPO::getStatus, ACTIVE)
                .orderByDesc(DatasetIndexTaskPO::getCreatedAt));
        return list.isEmpty() ? Optional.empty() : Optional.of(DatasetIndexTaskConverter.toDomain(list.get(0)));
    }

    @Override public Optional<DatasetIndexTask> findLatestByDataset(Long datasetId) {
        List<DatasetIndexTaskPO> list = mapper.selectList(new LambdaQueryWrapper<DatasetIndexTaskPO>()
                .eq(DatasetIndexTaskPO::getDatasetId, datasetId)
                .orderByDesc(DatasetIndexTaskPO::getCreatedAt).last("LIMIT 1"));
        return list.isEmpty() ? Optional.empty() : Optional.of(DatasetIndexTaskConverter.toDomain(list.get(0)));
    }

    @Override public List<DatasetIndexTask> findByStatus(DatasetIndexStatus status) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetIndexTaskPO>()
                        .eq(DatasetIndexTaskPO::getStatus, status.wire()))
                .stream().map(DatasetIndexTaskConverter::toDomain).toList();
    }

    @Override public DatasetIndexTask save(DatasetIndexTask task) {
        DatasetIndexTaskPO po = DatasetIndexTaskConverter.toPO(task);
        mapper.insert(po);
        return DatasetIndexTaskConverter.toDomain(po);
    }

    @Override public void update(DatasetIndexTask task) {
        mapper.updateById(DatasetIndexTaskConverter.toPO(task));
    }
}
