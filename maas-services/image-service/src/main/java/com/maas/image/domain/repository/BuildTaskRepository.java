/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.vo.BuildStatus;

import java.util.List;
import java.util.Optional;

/** 构建任务仓储（domain）。 */
public interface BuildTaskRepository {

    /** 按 ID。 */
    Optional<BuildTask> findById(Long id);

    /** 保存。 */
    BuildTask save(BuildTask task);

    /** 更新。 */
    void update(BuildTask task);

    /**
     * CAS 转换：仅当 status/version 匹配时更新，version+1。
     *
     * @param id            任务 ID
     * @param expectStatus  期望当前状态 wire
     * @param expectVersion 期望版本
     * @param sets          需更新的列（列名→值）
     * @return 影响行数（1 成功、0 冲突）
     */
    int casUpdate(Long id, String expectStatus, int expectVersion, java.util.Map<String, Object> sets);

    /** 刷新心跳/阶段（非状态变更）。 */
    void updateHeartbeat(Long id, String phase, java.time.OffsetDateTime phaseStartedAt,
                         java.time.OffsetDateTime heartbeatDeadline);

    /** 心跳超时的 RUNNING 任务。 */
    List<BuildTask> listRunningTimedOut(java.time.OffsetDateTime now, int limit);

    /** 清理超时的 CANCELLING 任务。 */
    List<BuildTask> listCancellingStale(java.time.OffsetDateTime deadline, int limit);

    /** 已结束任务（succeeded/failed/cancelled/abandoned，finished_at >= since，倒序，用于迟到结果对账）。 */
    List<BuildTask> listFinishedSince(java.time.OffsetDateTime since, int limit);

    /** 同租户+spec_hash 的活动任务（pending/queued/running/paused/cancelling）。 */
    Optional<BuildTask> findActiveBySpecHash(Long tenantId, String specHash);

    /** 同租户+spec_hash 最近一次成功任务（结果复用）。 */
    Optional<BuildTask> findLatestSucceededBySpecHash(Long tenantId, String specHash);

    /** 同租户+spec_hash 上一次成功任务（排除指定 id，用于 config diff）。 */
    Optional<BuildTask> findPreviousSucceededBySpecHash(Long tenantId, String specHash, Long excludeId);

    /** 可派发任务（pending 且 reason 为 null/ready）。 */
    List<BuildTask> listDispatchable(int limit);

    /** 等待依赖的任务（pending 且 reason=waiting_for_dependency）。 */
    List<BuildTask> listWaitingDependency(int limit);

    /** 设置 reason（非状态变更，CAS 由调用方保证）。 */
    void setReason(Long id, String reason);

    /** 写入依赖锁定 digest（jsonb）。 */
    void setDependencyDigests(Long id, String json);

    /** 产物仓库对应的最近构建任务（构建间依赖生产者）。 */
    java.util.Optional<BuildTask> findLatestByOutputRepository(String outputRepository);

    /** 因依赖失败而放弃的任务。 */
    java.util.List<BuildTask> listAbandonedByDependency(int limit);

    /** 到期的可重试失败任务。 */
    List<BuildTask> listDueRetry(java.time.OffsetDateTime now, int limit);

    /** 清除重试状态（next_retry_at/error_* 置空，设置 retry_count）。 */
    void clearRetryState(Long id, int retryCount);

    /** 分页。 */
    PageResult<BuildTask> page(BuildStatus status, long page, long size);

    /** 按规约分页查询构建。 */
    PageResult<BuildTask> pageBySpecId(Long specId, long page, long size);

    /** 批量统计各规约构建数（specId → count）。 */
    java.util.Map<Long, Long> countsBySpecIds(java.util.List<Long> specIds);

    /** 批量取各规约最近一次构建。 */
    java.util.Map<Long, BuildTask> latestBySpecIds(java.util.List<Long> specIds);

    /**
     * 扩展分页（多状态/关键词/时间范围/排序）。
     *
     * @param statuses 状态集合（空=全部）
     * @param keyword  关键词（ID/规约名/镜像名）
     * @param from     创建时间起
     * @param to       创建时间止
     * @param sort     排序：created|updated
     * @param page     页码
     * @param size     每页
     * @return 分页
     */
    PageResult<BuildTask> page(java.util.List<BuildStatus> statuses, String keyword,
                               java.time.OffsetDateTime from, java.time.OffsetDateTime to,
                               String sort, long page, long size);

    /** 各状态计数（wire → count）。 */
    java.util.Map<String, Long> countByStatus();

    /** 按状态。 */
    List<BuildTask> findByStatus(BuildStatus status);

    /** 按状态计数。 */
    long countByStatus(BuildStatus status);
}
