/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.image.domain.vo.ScannerTask;

import java.util.Optional;

/** 镜像内容扫描任务仓储（domain）。 */
public interface ScannerTaskRepository {

    /** 保存。 */
    void save(ScannerTask task);

    /** 按 ID。 */
    Optional<ScannerTask> findById(Long id);

    /** 取最早的待执行任务。 */
    Optional<ScannerTask> nextPending();

    /** 标记执行中。 */
    void markRunning(Long id, String nodeId);

    /** 标记结束。 */
    void markFinished(Long id, String status, String errorMessage);

    /** 最新一条内容扫描任务（按主体）。 */
    Optional<ScannerTask> findLatestBySubject(String subjectType, Long subjectId);

    /** 最新一条指定类型的内容扫描任务（按主体）。 */
    Optional<ScannerTask> findLatestBySubjectAndType(String subjectType, Long subjectId, String scanType);

    /** 是否存在指定主体的活动任务（pending/running）。 */
    boolean existsActive(String subjectType, Long subjectId, String scanType);

    /** 主体当前活动任务（pending/running）。 */
    Optional<ScannerTask> findActiveBySubject(String subjectType, Long subjectId);

    /** 取消/标记任务状态。 */
    void updateStatus(Long id, String status, String errorMessage);

    /** 重排为 pending（清空 node/started）。 */
    void resetPending(Long id);

    /** 将早于 deadline 的 running 任务标记 failed，返回条数。 */
    int failStale(java.time.OffsetDateTime deadline);

    /** 按状态列任务（队列视图，最多 limit 条）。 */
    java.util.List<ScannerTask> listByStatus(String status, int limit);

    /** 按主体查询扫描任务（升序）。 */
    java.util.List<ScannerTask> listBySubject(String subjectType, Long subjectId);
}
