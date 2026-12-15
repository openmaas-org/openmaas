/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.repository.DatasetScanTaskRepository;
import com.maas.dataset.domain.vo.DatasetScanStatus;
import com.maas.dataset.infrastructure.persistence.converter.DatasetScanTaskConverter;
import com.maas.dataset.infrastructure.persistence.mapper.DatasetScanTaskMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetScanTaskPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 数据集收尾扫描任务仓储实现。 */
@Repository
public class DatasetScanTaskRepositoryImpl implements DatasetScanTaskRepository {

    private static final List<String> ACTIVE = List.of(
            DatasetScanStatus.PENDING.wire(), DatasetScanStatus.RUNNING.wire());
    private static final List<String> TERMINAL = List.of(
            DatasetScanStatus.SUCCEEDED.wire(), DatasetScanStatus.CANCELLED.wire(),
            DatasetScanStatus.ABANDONED.wire());

    private final DatasetScanTaskMapper mapper;

    public DatasetScanTaskRepositoryImpl(DatasetScanTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<DatasetScanTask> findById(Long id) {
        return Optional.ofNullable(DatasetScanTaskConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<DatasetScanTask> findActive(Long datasetId, Integer datasetVersion) {
        List<DatasetScanTaskPO> list = mapper.selectList(new LambdaQueryWrapper<DatasetScanTaskPO>()
                .eq(DatasetScanTaskPO::getDatasetId, datasetId)
                .eq(DatasetScanTaskPO::getDatasetVersion, datasetVersion)
                .in(DatasetScanTaskPO::getStatus, ACTIVE)
                .orderByDesc(DatasetScanTaskPO::getCreatedAt));
        return list.isEmpty() ? Optional.empty() : Optional.of(DatasetScanTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public Optional<DatasetScanTask> findLatestByDataset(Long datasetId) {
        List<DatasetScanTaskPO> list = mapper.selectList(new LambdaQueryWrapper<DatasetScanTaskPO>()
                .eq(DatasetScanTaskPO::getDatasetId, datasetId)
                .orderByDesc(DatasetScanTaskPO::getCreatedAt).last("LIMIT 1"));
        return list.isEmpty() ? Optional.empty() : Optional.of(DatasetScanTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public List<DatasetScanTask> findByStatus(DatasetScanStatus status) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetScanTaskPO>()
                        .eq(DatasetScanTaskPO::getStatus, status.wire()))
                .stream().map(DatasetScanTaskConverter::toDomain).toList();
    }

    @Override
    public DatasetScanTask save(DatasetScanTask task) {
        DatasetScanTaskPO po = DatasetScanTaskConverter.toPO(task);
        mapper.insert(po);
        return DatasetScanTaskConverter.toDomain(po);
    }

    @Override
    public void update(DatasetScanTask task) {
        mapper.updateById(DatasetScanTaskConverter.toPO(task));
    }

    @Override
    public int casUpdate(Long id, String expectedWire, int expectedVersion, Map<String, Object> sets) {
        UpdateWrapper<DatasetScanTaskPO> w = new UpdateWrapper<>();
        w.eq("id", id).eq("status", expectedWire).eq("version", expectedVersion);
        sets.forEach(w::set);
        w.set("version", expectedVersion + 1);
        return mapper.update(null, w);
    }

    @Override
    public List<DatasetScanTask> listRunningStartedBefore(OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetScanTaskPO>()
                        .eq(DatasetScanTaskPO::getStatus, DatasetScanStatus.RUNNING.wire())
                        .lt(DatasetScanTaskPO::getStartedAt, cutoff)
                        .orderByAsc(DatasetScanTaskPO::getStartedAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(DatasetScanTaskConverter::toDomain).toList();
    }

    @Override
    public List<DatasetScanTask> listFailedFinishedBefore(OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetScanTaskPO>()
                        .eq(DatasetScanTaskPO::getStatus, DatasetScanStatus.FAILED.wire())
                        .lt(DatasetScanTaskPO::getFinishedAt, cutoff)
                        .orderByAsc(DatasetScanTaskPO::getFinishedAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(DatasetScanTaskConverter::toDomain).toList();
    }

    @Override
    public List<DatasetScanTask> listTerminalBefore(OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetScanTaskPO>()
                        .in(DatasetScanTaskPO::getStatus, TERMINAL)
                        .lt(DatasetScanTaskPO::getCreatedAt, cutoff)
                        .orderByAsc(DatasetScanTaskPO::getCreatedAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(DatasetScanTaskConverter::toDomain).toList();
    }

    @Override
    public int logicDeleteByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return mapper.deleteBatchIds(ids);
    }
}
