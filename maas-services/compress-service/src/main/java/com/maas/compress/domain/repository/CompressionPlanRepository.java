/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.compress.domain.entity.CompressionPlan;
import com.maas.compress.domain.entity.CompressionPlanListItem;
import com.maas.compress.domain.entity.CompressionPlanEdge;
import com.maas.compress.domain.entity.CompressionPlanRun;
import com.maas.compress.domain.entity.CompressionPlanStep;
import com.maas.compress.domain.entity.CompressionStepRun;

import java.util.List;
import java.util.Optional;

/**
 * 压缩方案仓储。
 *
 * <p>分层：domain。</p>
 */
public interface CompressionPlanRepository {

    CompressionPlan save(CompressionPlan plan);

    CompressionPlanStep saveStep(CompressionPlanStep step);

    CompressionPlanRun saveRun(CompressionPlanRun run);

    CompressionStepRun saveStepRun(CompressionStepRun stepRun);

    CompressionPlanEdge saveEdge(CompressionPlanEdge edge);

    Optional<CompressionPlan> findById(Long tenantId, Long planId);

    PageResult<CompressionPlanListItem> pagePlans(Long tenantId, String keyword, String status,
                                                   String method, java.time.LocalDate createdFrom,
                                                   java.time.LocalDate createdTo, String scope,
                                                   Long currentUserId, String sort,
                                                   long page, long size);

    Optional<CompressionPlan> findByJobId(Long tenantId, Long jobId);

    List<CompressionPlanStep> listSteps(Long tenantId, Long planId);

    List<CompressionPlanEdge> listEdges(Long tenantId, Long planId);

    List<CompressionPlanRun> listRunningRuns(int limit);

    Optional<CompressionPlanRun> latestRun(Long tenantId, Long planId);

    List<CompressionStepRun> listStepRuns(Long tenantId, Long runId);

    java.util.Optional<CompressionStepRun> findStepRun(Long tenantId, Long stepRunId);

    void updateStepRun(CompressionStepRun stepRun);

    void updateRun(CompressionPlanRun run);

    void updatePlanStatus(Long tenantId, Long planId, String status);

    /** 删除草稿 plan（仅 draft）。 */
    void deleteDraft(Long tenantId, Long planId);

    /** 归档方案（仅影响列表可见性）。 */
    void archive(Long tenantId, Long planId, Long userId);

    /** 取消归档。 */
    void unarchive(Long tenantId, Long planId);

    /** 清空 plan 步骤/边（草稿编辑）。 */
    void clearDefinition(Long tenantId, Long planId);

    /** 更新 plan 元信息/输入/hash/revision。 */
    void updatePlan(CompressionPlan plan);

    /** 保存画布布局 JSON。 */
    void saveLayout(Long tenantId, Long planId, String layoutJson);

    /** 读取画布布局 JSON。 */
    String findLayout(Long tenantId, Long planId);

    /** 尝试获取方案执行器租约。 */
    boolean tryAcquireExecutorLease(String owner, int ttlSeconds);
}
