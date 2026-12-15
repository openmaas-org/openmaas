/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.vo.ImportStatus;
import com.maas.dataset.infrastructure.persistence.converter.DatasetImportTaskConverter;
import com.maas.dataset.infrastructure.persistence.mapper.DatasetImportTaskMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetImportTaskPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 数据集导入任务仓储实现。 */
@Repository
public class DatasetImportTaskRepositoryImpl implements DatasetImportTaskRepository {

    private static final List<String> ACTIVE_STATUS =
            List.of(ImportStatus.PENDING.wire(), ImportStatus.RUNNING.wire());

    private final DatasetImportTaskMapper mapper;

    public DatasetImportTaskRepositoryImpl(DatasetImportTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<DatasetImportTask> findById(Long id) {
        return Optional.ofNullable(DatasetImportTaskConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<DatasetImportTask> findActiveByDatasetId(Long datasetId) {
        LambdaQueryWrapper<DatasetImportTaskPO> wrapper = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(DatasetImportTaskPO::getDatasetId, datasetId)
                .in(DatasetImportTaskPO::getStatus, ACTIVE_STATUS)
                .orderByDesc(DatasetImportTaskPO::getCreatedAt);
        List<DatasetImportTaskPO> list = mapper.selectList(wrapper);
        return list.isEmpty() ? Optional.empty()
                : Optional.ofNullable(DatasetImportTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public Optional<DatasetImportTask> findLatestByDatasetId(Long datasetId) {
        LambdaQueryWrapper<DatasetImportTaskPO> wrapper = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(DatasetImportTaskPO::getDatasetId, datasetId)
                .orderByDesc(DatasetImportTaskPO::getCreatedAt)
                .last("LIMIT 1");
        List<DatasetImportTaskPO> list = mapper.selectList(wrapper);
        return list.isEmpty() ? Optional.empty()
                : Optional.ofNullable(DatasetImportTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public java.util.Map<Long, DatasetImportTask> findLatestByDatasetIds(
            java.util.Collection<Long> datasetIds) {
        if (datasetIds == null || datasetIds.isEmpty()) {
            return java.util.Map.of();
        }
        // 一次 IN 查询按创建时间倒序，内存取每数据集首条，避免 N+1
        LambdaQueryWrapper<DatasetImportTaskPO> wrapper = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .in(DatasetImportTaskPO::getDatasetId, datasetIds)
                .orderByDesc(DatasetImportTaskPO::getCreatedAt);
        java.util.Map<Long, DatasetImportTask> latest = new java.util.LinkedHashMap<>();
        for (DatasetImportTaskPO po : mapper.selectList(wrapper)) {
            latest.putIfAbsent(po.getDatasetId(), DatasetImportTaskConverter.toDomain(po));
        }
        return latest;
    }

    @Override
    public List<DatasetImportTask> findByStatus(ImportStatus status) {
        return mapper.selectList(new LambdaQueryWrapper<DatasetImportTaskPO>()
                        .eq(DatasetImportTaskPO::getStatus, status.wire())
                        .orderByAsc(DatasetImportTaskPO::getCreatedAt)).stream()
                .map(DatasetImportTaskConverter::toDomain)
                .toList();
    }

    @Override
    public DatasetImportTask save(DatasetImportTask task) {
        DatasetImportTaskPO po = DatasetImportTaskConverter.toPO(task);
        mapper.insert(po);
        return DatasetImportTaskConverter.toDomain(po);
    }

    @Override
    public void update(DatasetImportTask task) {
        mapper.updateById(DatasetImportTaskConverter.toPO(task));
    }

    @Override
    public PageResult<DatasetImportTask> pageByDataset(Long datasetId, ImportStatus status,
                                                       long page, long size) {        LambdaQueryWrapper<DatasetImportTaskPO> wrapper = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(DatasetImportTaskPO::getDatasetId, datasetId)
                .eq(status != null, DatasetImportTaskPO::getStatus, status == null ? null : status.wire())
                .orderByDesc(DatasetImportTaskPO::getCreatedAt);
        return toPage(mapper.selectPage(new Page<>(page, size), wrapper));
    }

    @Override
    public PageResult<DatasetImportTask> page(ImportStatus status, long page, long size) {
        LambdaQueryWrapper<DatasetImportTaskPO> wrapper = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(status != null, DatasetImportTaskPO::getStatus, status == null ? null : status.wire())
                .orderByDesc(DatasetImportTaskPO::getCreatedAt);
        return toPage(mapper.selectPage(new Page<>(page, size), wrapper));
    }

    private PageResult<DatasetImportTask> toPage(Page<DatasetImportTaskPO> result) {
        List<DatasetImportTask> records = result.getRecords().stream()
                .map(DatasetImportTaskConverter::toDomain)
                .toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    private static final java.util.List<String> TERMINAL_WIRE =
            java.util.List.of(ImportStatus.SUCCEEDED.wire(), ImportStatus.CANCELLED.wire(), ImportStatus.ABANDONED.wire());

    @Override
    public int casUpdate(Long id, String expectedWire, int expectedVersion, java.util.Map<String, Object> sets) {
        UpdateWrapper<DatasetImportTaskPO> w = new UpdateWrapper<>();
        w.eq("id", id).eq("status", expectedWire).eq("version", expectedVersion);
        sets.forEach(w::set);
        w.set("version", expectedVersion + 1);
        return mapper.update(null, w);
    }

    @Override
    public java.util.List<DatasetImportTask> listRunningStartedBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<DatasetImportTaskPO> w = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(DatasetImportTaskPO::getStatus, ImportStatus.RUNNING.wire())
                .lt(DatasetImportTaskPO::getStartedAt, cutoff)
                .orderByAsc(DatasetImportTaskPO::getStartedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(DatasetImportTaskConverter::toDomain).toList();
    }

    @Override
    public java.util.List<DatasetImportTask> listRunningStaleBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<DatasetImportTaskPO> w = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(DatasetImportTaskPO::getStatus, ImportStatus.RUNNING.wire())
                .lt(DatasetImportTaskPO::getUpdatedAt, cutoff)
                .orderByAsc(DatasetImportTaskPO::getUpdatedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(DatasetImportTaskConverter::toDomain).toList();
    }

    @Override
    public java.util.List<DatasetImportTask> listFailedFinishedBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<DatasetImportTaskPO> w = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(DatasetImportTaskPO::getStatus, ImportStatus.FAILED.wire())
                .lt(DatasetImportTaskPO::getFinishedAt, cutoff)
                .orderByAsc(DatasetImportTaskPO::getFinishedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(DatasetImportTaskConverter::toDomain).toList();
    }

    @Override
    public java.util.List<DatasetImportTask> listTerminalBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<DatasetImportTaskPO> w = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .in(DatasetImportTaskPO::getStatus, TERMINAL_WIRE)
                .lt(DatasetImportTaskPO::getCreatedAt, cutoff)
                .orderByAsc(DatasetImportTaskPO::getCreatedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(DatasetImportTaskConverter::toDomain).toList();
    }

    @Override
    public java.util.List<DatasetImportTask> listTerminalByDataset(Long datasetId, int limit) {
        LambdaQueryWrapper<DatasetImportTaskPO> w = new LambdaQueryWrapper<DatasetImportTaskPO>()
                .eq(DatasetImportTaskPO::getDatasetId, datasetId)
                .in(DatasetImportTaskPO::getStatus, TERMINAL_WIRE)
                .orderByDesc(DatasetImportTaskPO::getCreatedAt);
        if (limit > 0) {
            w.last("limit " + limit);
        }
        return mapper.selectList(w).stream().map(DatasetImportTaskConverter::toDomain).toList();
    }

    @Override
    public java.util.List<Long> listDistinctDatasetIds() {
        QueryWrapper<DatasetImportTaskPO> w = new QueryWrapper<>();
        w.select("distinct dataset_id");
        return mapper.selectObjs(w).stream().filter(java.util.Objects::nonNull)
                .map(o -> ((Number) o).longValue()).toList();
    }

    @Override
    public int logicDeleteByIds(java.util.List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return mapper.deleteByIds(ids);
    }
}
