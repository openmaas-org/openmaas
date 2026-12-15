/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.maas.dataset.domain.entity.DatasetTransformTask;
import com.maas.dataset.domain.repository.DatasetTransformTaskRepository;
import com.maas.dataset.domain.vo.DatasetTransformStatus;
import com.maas.dataset.infrastructure.persistence.converter.DatasetTransformTaskConverter;
import com.maas.dataset.infrastructure.persistence.mapper.DatasetTransformTaskMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetTransformTaskPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 数据集派生处理任务仓储实现。 */
@Repository
public class DatasetTransformTaskRepositoryImpl implements DatasetTransformTaskRepository {

    private static final List<String> ACTIVE = List.of(
            DatasetTransformStatus.PENDING.wire(), DatasetTransformStatus.RUNNING.wire());

    private final DatasetTransformTaskMapper mapper;

    public DatasetTransformTaskRepositoryImpl(DatasetTransformTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<DatasetTransformTask> findById(Long id) {
        return Optional.ofNullable(DatasetTransformTaskConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<DatasetTransformTask> findActive(Long datasetId, Integer sourceVersion) {
        List<DatasetTransformTaskPO> list = mapper.selectList(new LambdaQueryWrapper<DatasetTransformTaskPO>()
                .eq(DatasetTransformTaskPO::getDatasetId, datasetId)
                .eq(DatasetTransformTaskPO::getSourceVersion, sourceVersion)
                .in(DatasetTransformTaskPO::getStatus, ACTIVE)
                .orderByDesc(DatasetTransformTaskPO::getCreatedAt));
        return list.isEmpty() ? Optional.empty() : Optional.of(DatasetTransformTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public Optional<DatasetTransformTask> findLatestByDataset(Long datasetId) {
        List<DatasetTransformTaskPO> list = mapper.selectList(new LambdaQueryWrapper<DatasetTransformTaskPO>()
                .eq(DatasetTransformTaskPO::getDatasetId, datasetId)
                .orderByDesc(DatasetTransformTaskPO::getCreatedAt).last("LIMIT 1"));
        return list.isEmpty() ? Optional.empty() : Optional.of(DatasetTransformTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public List<DatasetTransformTask> listByDataset(Long datasetId) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetTransformTaskPO>()
                        .eq(DatasetTransformTaskPO::getDatasetId, datasetId)
                        .orderByDesc(DatasetTransformTaskPO::getCreatedAt))
                .stream().map(DatasetTransformTaskConverter::toDomain).toList();
    }

    @Override
    public List<DatasetTransformTask> findByStatus(DatasetTransformStatus status) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetTransformTaskPO>()
                        .eq(DatasetTransformTaskPO::getStatus, status.wire()))
                .stream().map(DatasetTransformTaskConverter::toDomain).toList();
    }

    @Override
    public DatasetTransformTask save(DatasetTransformTask task) {
        DatasetTransformTaskPO po = DatasetTransformTaskConverter.toPO(task);
        mapper.insert(po);
        return DatasetTransformTaskConverter.toDomain(po);
    }

    @Override
    public void update(DatasetTransformTask task) {
        mapper.updateById(DatasetTransformTaskConverter.toPO(task));
    }

    @Override
    public int casUpdate(Long id, String expectedWire, int expectedVersion, Map<String, Object> sets) {
        UpdateWrapper<DatasetTransformTaskPO> w = new UpdateWrapper<>();
        w.eq("id", id).eq("status", expectedWire).eq("version", expectedVersion);
        sets.forEach(w::set);
        w.set("version", expectedVersion + 1);
        return mapper.update(null, w);
    }
}
