/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.repository;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.basemodel.domain.vo.PullTaskQuery;
import com.maas.common.core.result.PageResult;

import java.util.List;
import java.util.Optional;

/**
 * 拉取任务仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface ModelPullTaskRepository {

    /**
     * 按 ID 查询。
     *
     * @param id 任务 ID
     * @return 任务，可空
     */
    Optional<ModelPullTask> findById(Long id);

    /**
     * 查询某基模进行中（pending/running）的任务，用于并发防重。
     *
     * @param baseModelId 基模 ID
     * @return 任务，可空
     */
    Optional<ModelPullTask> findActiveByBaseModelId(Long baseModelId);

    /**
     * 查询某基模最近一次任务，用于列表/详情展示。
     *
     * @param baseModelId 基模 ID
     * @return 任务，可空
     */
    Optional<ModelPullTask> findLatestByBaseModelId(Long baseModelId);

    /**
     * 按状态查询任务（当前租户）。
     *
     * @param status 任务状态
     * @return 任务列表
     */
    List<ModelPullTask> findByStatus(PullStatus status);

    /** 列出早于 cutoff 的终态任务（清理）。 */
    List<ModelPullTask> listTerminalBefore(java.time.OffsetDateTime cutoff, int limit);

    /** 列出某基模终态任务（按创建倒序，最多 limit；limit<=0 表示全部）。 */
    List<ModelPullTask> listTerminalByModel(Long baseModelId, int limit);

    /** 逻辑删除（置删除位）。 */
    int logicDeleteByIds(List<Long> ids);

    /** 全部有拉取任务的基模 ID（去重）。 */
    List<Long> listDistinctBaseModelIds();

    /**
     * 新增任务并回填 ID。
     *
     * @param task 任务
     * @return 持久化后的任务
     */
    ModelPullTask save(ModelPullTask task);

    /**
     * 更新任务（状态/进度/结果，乐观锁）。
     *
     * @param task 任务
     */
    void update(ModelPullTask task);

    /**
     * CAS 更新：以期望状态 + 乐观锁版本为条件更新（ADR-0013 转换单入口）。
     *
     * @param id              任务 ID
     * @param expectedWire    期望状态 wire
     * @param expectedVersion 期望版本
     * @param sets            更新列
     * @return 影响行数（1 成功）
     */
    int casUpdate(Long id, String expectedWire, int expectedVersion, java.util.Map<String, Object> sets);

    /** RUNNING 且开始时间早于 cutoff（看门狗超时）。 */
    List<ModelPullTask> listRunningStartedBefore(java.time.OffsetDateTime cutoff, int limit);

    /** RUNNING 且「最后活动时间(updated_at)」早于 cutoff（看门狗无进展超时；长任务只要持续上报进度就不误杀）。 */
    List<ModelPullTask> listRunningStaleBefore(java.time.OffsetDateTime cutoff, int limit);

    /** FAILED 且失败时间早于 cutoff（自动重试扫描）。 */
    List<ModelPullTask> listFailedFinishedBefore(java.time.OffsetDateTime cutoff, int limit);

    /**
     * 按基模分页查询拉取历史（创建时间倒序）。
     *
     * @param baseModelId 基模 ID
     * @param query       查询条件
     * @param page        页码，1-based
     * @param size        每页条数
     * @return 分页结果
     */
    PageResult<ModelPullTask> pageByBaseModelId(Long baseModelId, PullTaskQuery query, long page, long size);

    /**
     * 全量分页查询拉取任务（可按状态过滤，创建时间倒序）。
     *
     * @param query 查询条件
     * @param page  页码，1-based
     * @param size  每页条数
     * @return 分页结果
     */
    PageResult<ModelPullTask> page(PullTaskQuery query, long page, long size);
}
