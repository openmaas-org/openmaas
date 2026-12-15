/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.vo.ImagePullTask;

import java.util.Optional;

/** 基础镜像拉取任务仓储（domain）。 */
public interface ImagePullTaskRepository {

    /** 保存。 */
    void save(ImagePullTask task);

    /** 按 ID。 */
    Optional<ImagePullTask> findById(Long id);

    /** 取最早的待执行任务。 */
    Optional<ImagePullTask> nextPending();

    /** 标记执行中（attempts+1）。 */
    void markRunning(Long id);

    /** 更新进度。 */
    void updateProgress(Long id, long doneBytes, long totalBytes);

    /** 标记结束。 */
    void markFinished(Long id, String status, String errorMessage);

    /** 标记重试（回到 pending 并设置退避时间）。 */
    void markRetry(Long id, java.time.OffsetDateTime retryAfter, String errorMessage);

    /** 按状态计数。 */
    long countByStatus(String status);

    /** 将超时的 running 任务标记为失败，返回数量。 */
    int failStaleRunning(long minutes);

    /** 重启自愈：将陈旧 running 任务重新入队（保留 .part 断点续传），超过最大尝试次数者置失败。 */
    int requeueStaleRunning(long minutes);

    /** 清理已结束任务（逻辑删除），返回数量。 */
    int deleteFinished();

    /** 物理删除已结束任务，返回数量。 */
    int deleteFinishedPhysical();

    /** 最近任务（可按状态/批次过滤）。 */
    java.util.List<ImagePullTask> list(String status, String batchId, int limit);

    /** 标记取消（仅 pending/running）。 */
    void markCancelled(Long id);

    /** 逻辑删除指定已结束任务（succeeded/failed/cancelled）。 */
    int deleteFinishedByIds(java.util.Collection<Long> ids);

    /** 物理删除指定已结束任务。 */
    int deleteByIdsPhysical(java.util.Collection<Long> ids);

    /** 暂停任务（pending/running → paused）。 */
    void markPaused(Long id);

    /** 记录执行器（实例/主机）。 */
    void setExecutor(Long id, String executorId, String executorHost);

    /** 批量查询执行器（任务列表展示）。 */
    java.util.Map<Long, String[]> executorByIds(java.util.Collection<Long> ids);

    /** 某基础镜像最近的进行中任务。 */
    Optional<ImagePullTask> findActiveByBaseImage(Long baseImageId);

    /** 最近一条可恢复的暂停任务。 */
    Optional<ImagePullTask> findLatestPausedByBaseImage(Long baseImageId);
}
