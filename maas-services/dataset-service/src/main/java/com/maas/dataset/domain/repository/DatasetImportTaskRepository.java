/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.vo.ImportStatus;

import java.util.List;
import java.util.Optional;

/**
 * 数据集导入任务仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface DatasetImportTaskRepository {

    /** 按 ID 查询。 */
    Optional<DatasetImportTask> findById(Long id);

    /** 某数据集的进行中任务（并发防重）。 */
    Optional<DatasetImportTask> findActiveByDatasetId(Long datasetId);

    /** 某数据集最近一次导入任务（按创建时间倒序，供展示已注册仓库）。 */
    Optional<DatasetImportTask> findLatestByDatasetId(Long datasetId);

    /** 批量：各数据集最近一次导入任务（key=datasetId）。 */
    java.util.Map<Long, DatasetImportTask> findLatestByDatasetIds(java.util.Collection<Long> datasetIds);

    /** 按状态查询（当前租户）。 */
    List<DatasetImportTask> findByStatus(ImportStatus status);

    /** 新增并回填 ID。 */
    DatasetImportTask save(DatasetImportTask task);

    /** 更新。 */
    void update(DatasetImportTask task);

    /** 按数据集分页（创建时间倒序）。 */
    PageResult<DatasetImportTask> pageByDataset(Long datasetId, ImportStatus status, long page, long size);

    /** 全量分页（可按状态，创建时间倒序）。 */
    PageResult<DatasetImportTask> page(ImportStatus status, long page, long size);

    /** CAS 更新：以期望状态 + 乐观锁版本做条件更新。 */
    int casUpdate(Long id, String expectedWire, int expectedVersion, java.util.Map<String, Object> sets);

    /** RUNNING 且开始时间早于 cutoff（看门狗超时）。 */
    List<DatasetImportTask> listRunningStartedBefore(java.time.OffsetDateTime cutoff, int limit);

    /** RUNNING 且「最后活动时间(updated_at)」早于 cutoff（看门狗无进展超时；长任务持续上报进度不误杀）。 */
    List<DatasetImportTask> listRunningStaleBefore(java.time.OffsetDateTime cutoff, int limit);

    /** FAILED 且失败时间早于 cutoff（自动重试扫描）。 */
    List<DatasetImportTask> listFailedFinishedBefore(java.time.OffsetDateTime cutoff, int limit);

    /** 终态且创建时间早于 cutoff（保留清理）。 */
    List<DatasetImportTask> listTerminalBefore(java.time.OffsetDateTime cutoff, int limit);

    /** 某数据集终态任务（创建倒序）。 */
    List<DatasetImportTask> listTerminalByDataset(Long datasetId, int limit);

    /** 全部有导入任务的 datasetId（去重）。 */
    List<Long> listDistinctDatasetIds();

    /** 逻辑删除。 */
    int logicDeleteByIds(List<Long> ids);
}
