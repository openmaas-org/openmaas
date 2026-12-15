/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.dataset.app.dto.DatasetPageQuery;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetQuery;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 数据集读服务（app 层）。
 *
 * <p>分层：app。</p>
 */
@Service
public class DatasetQueryService {

    private final DatasetRepository datasetRepository;
    private final DatasetImportTaskRepository importTaskRepository;

    public DatasetQueryService(DatasetRepository datasetRepository,
                               DatasetImportTaskRepository importTaskRepository) {
        this.datasetRepository = datasetRepository;
        this.importTaskRepository = importTaskRepository;
    }

    /**
     * 最近一次导入的仓库 ID（供展示“已注册仓库”）。
     *
     * @param datasetId 数据集 ID
     * @return 仓库 ID，无则 null
     */
    public String latestRepoId(Long datasetId) {
        return importTaskRepository.findLatestByDatasetId(datasetId)
                .map(DatasetImportTask::getRepoId)
                .orElse(null);
    }

    /**
     * 某数据集最近一次导入任务（列表/详情展示最近导入进度）。
     *
     * @param datasetId 数据集 ID
     * @return 导入任务，无则 null
     */
    public DatasetImportTask latestImport(Long datasetId) {
        return importTaskRepository.findLatestByDatasetId(datasetId).orElse(null);
    }

    /**
     * 批量查询各数据集最近一次导入任务（避免列表 N+1）。
     *
     * @param datasetIds 数据集 ID 列表
     * @return datasetId → 最近导入任务
     */
    public java.util.Map<Long, DatasetImportTask> latestImports(java.util.List<Long> datasetIds) {
        return importTaskRepository.findLatestByDatasetIds(datasetIds);
    }

    /**
     * 分页查询数据集。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    public PageResult<Dataset> page(DatasetPageQuery query) {
        DatasetQuery domainQuery = new DatasetQuery(query.keyword(), query.taskType(), query.purpose(),
                query.status(), query.modality(), query.origin(), query.format(),
                query.minSizeBytes(), query.maxSizeBytes(), query.minRowCount(), query.maxRowCount(),
                Boolean.TRUE.equals(query.latestOnly()));
        return datasetRepository.page(domainQuery, query.page(), query.size());
    }

    /**
     * 查询数据集详情。
     *
     * @param id 数据集 ID
     * @return 数据集
     * @throws BizException 不存在返回 40400
     */
    public Dataset detail(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }

    /**
     * 按来源 + 仓库 ID 查询最新版本。
     *
     * @param origin       来源
     * @param sourceRepoId 仓库 ID
     * @return 最新版本列表
     */
    public List<Dataset> findBySource(String origin, String sourceRepoId) {
        return datasetRepository.findBySource(origin, sourceRepoId);
    }

    /**
     * 查询同名数据集的所有版本（版本倒序）。
     *
     * @param name 数据集名
     * @return 版本列表，不存在返回空列表
     */
    public List<Dataset> listVersions(String name) {
        return datasetRepository.findVersions(name);
    }

    /**
     * 查询同名数据集的最新版本。
     *
     * @param name 数据集名
     * @return 最新版本
     * @throws BizException 无任何版本返回 40400
     */
    public Dataset latest(String name) {
        return datasetRepository.findVersions(name).stream()
                .filter(dataset -> Boolean.TRUE.equals(dataset.getIsLatest()))
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在: " + name));
    }
}
