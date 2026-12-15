/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingJobQuery;

import java.util.List;
import java.util.Optional;

/**
 * 训练任务仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface TrainingJobRepository {

    /**
     * 按 ID 查询。
     *
     * @param id 任务 ID
     * @return 任务，可空
     */
    Optional<TrainingJob> findById(Long id);

    /**
     * 按名称查询最近任务（Runner 幂等）。
     *
     * @param name 任务名称
     * @return 任务，可空
     */
    Optional<TrainingJob> findByName(String name);

    /**
     * 活跃作业 ID（running/paused/cancelling），供节点回收孤儿容器。
     *
     * @return 活跃作业 ID 列表
     */
    java.util.List<Long> listActiveIds();


    /**
     * 新增并回填 ID。
     *
     * @param job 任务
     * @return 持久化后的任务
     */
    TrainingJob save(TrainingJob job);

    /**
     * 更新。
     *
     * @param job 任务
     */
    void update(TrainingJob job);

    /**
     * 分页查询。
     *
     * @param query 查询条件
     * @param page  页码，1-based
     * @param size  每页条数
     * @return 分页结果
     */
    PageResult<TrainingJob> page(TrainingJobQuery query, long page, long size);

    /**
     * 按状态查询任务（当前租户）。
     *
     * @param status 状态
     * @return 任务列表
     */
    List<TrainingJob> findByStatus(JobStatus status);
}
