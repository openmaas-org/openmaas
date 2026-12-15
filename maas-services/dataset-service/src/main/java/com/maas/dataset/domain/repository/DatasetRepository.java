/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.repository;

import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.vo.DatasetQuery;
import com.maas.common.core.result.PageResult;

import java.util.List;
import java.util.Optional;

/**
 * 数据集仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface DatasetRepository {

    /**
     * 按 ID 查询。
     *
     * @param id 数据集 ID
     * @return 数据集，可空
     */
    Optional<Dataset> findById(Long id);

    /**
     * 按名称 + 版本查询，用于注册去重。
     *
     * @param name    名称
     * @param version 版本
     * @return 数据集，可空
     */
    Optional<Dataset> findByNameAndVersion(String name, Integer version);

    /** 按来源 + 仓库 ID 查询最新已注册版本（重复导入提示）。 */
    List<Dataset> findBySource(String origin, String sourceRepoId);

    /**
     * 将同名数据集的历史版本标记为非最新（新建更高版本时调用）。
     *
     * @param name 数据集名
     */
    void clearLatest(String name);

    /**
     * 查询同名数据集的所有版本（按版本倒序）。
     *
     * @param name 数据集名
     * @return 版本列表
     */
    List<Dataset> findVersions(String name);

    /**
     * 新增并回填 ID。
     *
     * @param dataset 数据集
     * @return 持久化后的数据集
     */
    Dataset save(Dataset dataset);

    /**
     * 更新（含状态与存储字段）。
     *
     * @param dataset 数据集
     */
    void update(Dataset dataset);

    /**
     * 分页查询。
     *
     * @param query 查询条件
     * @param page  页码，1-based
     * @param size  每页条数
     * @return 分页结果
     */
    PageResult<Dataset> page(DatasetQuery query, long page, long size);

    /**
     * 软删除。
     *
     * @param id 数据集 ID
     */
    void softDelete(Long id);
}
