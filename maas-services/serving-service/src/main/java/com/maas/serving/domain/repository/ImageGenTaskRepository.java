/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.common.core.result.PageResult;
import com.maas.serving.domain.vo.ImageGenStatus;
import com.maas.serving.domain.vo.ImageGenTaskScope;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 图像生成任务仓储（ADR-0018）。
 *
 * <p>分层：domain。队列语义由基础设施实现，domain 不感知 SQL。</p>
 */
public interface ImageGenTaskRepository {

    /** 保存新任务。 */
    ImageGenTask save(ImageGenTask task);

    /** 更新任务。 */
    void update(ImageGenTask task);

    /** 删除任务。 */
    void deleteById(Long id);

    /** 只更新状态/租约/进度字段，避免覆盖并发写入的快照字段。 */
    void updateProgress(ImageGenTask task);

    /** 只更新快照摘要字段，避免覆盖并发写入的进度字段。 */
    void updateSnapshot(ImageGenTask task);

    /** 按 ID 查询。 */
    Optional<ImageGenTask> findById(Long id);

    /** 租户内分页查询（status 可空；scope 控制活跃/最近/全部）。 */
    PageResult<ImageGenTask> page(ImageGenStatus status, ImageGenTaskScope scope, long page, long size);

    /** 按租户 + 幂等键查询。 */
    Optional<ImageGenTask> findByIdempotencyKey(Long tenantId, String key);

    /**
     * 原子领取下一条 queued 任务。
     *
     * @param workerId     worker ID
     * @param leaseSeconds 租约秒数
     * @return 已领取任务
     */
    Optional<ImageGenTask> leaseNext(Long tenantId, String workerId, int leaseSeconds);

    /** 查询 queued 任务（跨租户；调度器使用）。 */
    List<ImageGenTask> findQueued(int limit);

    /** 按 ID 查询（不附加租户条件；调度器使用）。 */
    Optional<ImageGenTask> findByIdAny(Long id);

    /** 查询某 worker 名下的所有非终态任务（worker 重启对账）。 */
    List<ImageGenTask> findActiveByWorker(String workerId);

    /** 条件领取指定 queued 任务。 */
    Optional<ImageGenTask> leaseTask(Long id, String workerId, int leaseSeconds);

    /** 条件领取指定 queued 任务，记录 worker bootId 与租约令牌。 */
    Optional<ImageGenTask> leaseTask(Long id, String workerId, String workerBootId,
                                     String leaseToken, int leaseSeconds);

    /** 下发失败：退回 queued。 */
    boolean requeueLease(Long id, String workerId);

    /** worker 重启：保留任务 ID/创建时间，回到 queued 并提升恢复优先级。 */
    boolean requeueAfterWorkerRestart(Long id, String workerId, int recoveryPriority);

    /** queued 任务直接失败。 */
    boolean failQueued(Long id, String code, String message);

    /** 查询租约已过期的非终态任务。 */
    List<ImageGenTask> findExpiredLeases(OffsetDateTime now, int limit);

    /** 统计某状态行数。 */
    long countByStatus(ImageGenStatus status);

    /** 最早 queued 任务创建时间。 */
    Optional<OffsetDateTime> oldestQueuedAt(Long tenantId);

    /** 条件续租；成功返回 true。 */
    boolean renewLease(Long id, String workerId, OffsetDateTime leaseUntil, OffsetDateTime now);

    /** 条件回收过期租约；成功返回 true。 */
    boolean requeueExpired(Long id, OffsetDateTime now);

    /** 条件置失败；成功返回 true。 */
    boolean failExpired(Long id, OffsetDateTime now, String code, String message);

    /** 查询 queued 超时任务。 */
    List<ImageGenTask> findTimedOutQueued(OffsetDateTime deadline, int limit);

    /** queued 超时置失败。 */
    boolean failQueueTimeout(Long id);
}
