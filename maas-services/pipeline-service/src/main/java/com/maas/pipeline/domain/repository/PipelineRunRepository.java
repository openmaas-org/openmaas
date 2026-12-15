/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.vo.PipelineRunQuery;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 流水线运行仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineRunRepository {

    /** 保存。 */
    PipelineRun save(PipelineRun run);

    /** 更新。 */
    void update(PipelineRun run);

    /** 按运行 ID 查询。 */
    Optional<PipelineRun> findByRunId(String runId);

    /** 领取一个可执行运行（SKIP LOCKED；实现层必须使用事务）。 */
    Optional<PipelineRun> claimNext(String leaseOwner, OffsetDateTime leaseUntil);

    /** 续租。 */
    boolean renewLease(Long id, String leaseOwner, OffsetDateTime leaseUntil);

    /** 分页查询。 */
    PageResult<PipelineRun> page(PipelineRunQuery query, long page, long size);

    /** 领取租约过期的运行。 */
    Optional<PipelineRun> claimExpired(String leaseOwner, OffsetDateTime leaseUntil);

    /** 将租约耗尽的运行置为失败。 */
    int failExpiredLeases();

    /** 查询已请求取消的运行。 */
    java.util.List<PipelineRun> findRunningCancelRequested();

    /** 查询超时未提醒的待审批运行。 */
    java.util.List<PipelineRun> findPendingApprovalBefore(java.time.OffsetDateTime cutoff, int limit);
}
