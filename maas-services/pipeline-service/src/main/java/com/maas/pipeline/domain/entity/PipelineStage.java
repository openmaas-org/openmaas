/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.entity;

import com.maas.pipeline.domain.statemachine.PipelineStageStateMachine;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import com.maas.pipeline.domain.vo.PipelineStageStatus;

import java.time.OffsetDateTime;

/**
 * 流水线阶段。
 *
 * <p>分层：domain。复用资源仍置 SUCCEEDED，通过 reused 区分。</p>
 */
public class PipelineStage {

    /** 主键。 */
    private Long id;
    /** 租户 ID。 */
    private Long tenantId;
    /** 运行 ID。 */
    private String runId;
    /** 阶段键。 */
    private PipelineStageKey stageKey;
    /** 阶段顺序。 */
    private int stageOrder;
    /** 状态。 */
    private PipelineStageStatus status;
    /** 是否复用。 */
    private boolean reused;
    /** 来源类型。 */
    private String sourceType;
    /** 来源 ID。 */
    private Long sourceId;
    /** 执行次数。 */
    private int attempt;
    /** 实际执行节点 ID。 */
    private String nodeId;
    /** 配置 JSON。 */
    private String configJson;
    /** 指标 JSON。 */
    private String metricsJson;
    /** 开始时间。 */
    private OffsetDateTime startedAt;
    /** 结束时间。 */
    private OffsetDateTime finishedAt;
    /** 错误码。 */
    private String errorCode;
    /** 错误信息。 */
    private String errorMessage;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;

    /** 开始执行。 */
    public void start() {
        PipelineStageStateMachine.assertTransition(status, PipelineStageStatus.RUNNING);
        this.status = PipelineStageStatus.RUNNING;
        this.attempt++;
        this.startedAt = OffsetDateTime.now();
        this.finishedAt = null;
        this.errorCode = null;
        this.errorMessage = null;
    }

    /** 成功。 */
    public void succeed(String type, Long id, boolean wasReused, String metrics) {
        PipelineStageStateMachine.assertTransition(status, PipelineStageStatus.SUCCEEDED);
        this.status = PipelineStageStatus.SUCCEEDED;
        this.sourceType = type;
        this.sourceId = id;
        this.reused = wasReused;
        this.metricsJson = metrics;
        this.errorCode = null;
        this.errorMessage = null;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 失败。 */
    public void fail(String code, String message) {
        if (status == PipelineStageStatus.FAILED) {
            this.errorCode = code;
            this.errorMessage = message;
            return;
        }
        PipelineStageStateMachine.assertTransition(status, PipelineStageStatus.FAILED);
        this.status = PipelineStageStatus.FAILED;
        this.errorCode = code;
        this.errorMessage = message;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 跳过。 */
    public void skip() {
        PipelineStageStateMachine.assertTransition(status, PipelineStageStatus.SKIPPED);
        this.status = PipelineStageStatus.SKIPPED;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 取消。 */
    public void cancel() {
        PipelineStageStateMachine.assertTransition(status, PipelineStageStatus.CANCELLED);
        this.status = PipelineStageStatus.CANCELLED;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 重置为等待重试。 */
    public void resetForRetry() {
        PipelineStageStateMachine.assertTransition(status, PipelineStageStatus.PENDING);
        this.status = PipelineStageStatus.PENDING;
        this.reused = false;
        this.sourceType = null;
        this.sourceId = null;
        this.startedAt = null;
        this.finishedAt = null;
        this.nodeId = null;
        this.errorCode = null;
        this.errorMessage = null;
    }

    /** 主键。 */
    public Long getId() { return id; }
    /** 设置主键。 */
    public void setId(Long id) { this.id = id; }
    /** 租户。 */
    public Long getTenantId() { return tenantId; }
    /** 设置租户。 */
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    /** 运行 ID。 */
    public String getRunId() { return runId; }
    /** 设置运行 ID。 */
    public void setRunId(String runId) { this.runId = runId; }
    /** 阶段键。 */
    public PipelineStageKey getStageKey() { return stageKey; }
    /** 设置阶段键。 */
    public void setStageKey(PipelineStageKey stageKey) { this.stageKey = stageKey; }
    /** 顺序。 */
    public int getStageOrder() { return stageOrder; }
    /** 设置顺序。 */
    public void setStageOrder(int stageOrder) { this.stageOrder = stageOrder; }
    /** 状态。 */
    public PipelineStageStatus getStatus() { return status; }
    /** 设置状态。 */
    public void setStatus(PipelineStageStatus status) { this.status = status; }
    /** 是否复用。 */
    public boolean isReused() { return reused; }
    /** 设置复用。 */
    public void setReused(boolean reused) { this.reused = reused; }
    /** 来源类型。 */
    public String getSourceType() { return sourceType; }
    /** 设置来源类型。 */
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }
    /** 来源 ID。 */
    public Long getSourceId() { return sourceId; }
    /** 设置来源 ID。 */
    public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
    /** 执行次数。 */
    public int getAttempt() { return attempt; }
    /** 设置执行次数。 */
    public void setAttempt(int attempt) { this.attempt = attempt; }
    /** 实际节点。 */
    public String getNodeId() { return nodeId; }
    /** 设置实际节点。 */
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    /** 配置。 */
    public String getConfigJson() { return configJson; }
    /** 设置配置。 */
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    /** 指标。 */
    public String getMetricsJson() { return metricsJson; }
    /** 设置指标。 */
    public void setMetricsJson(String metricsJson) { this.metricsJson = metricsJson; }
    /** 开始时间。 */
    public OffsetDateTime getStartedAt() { return startedAt; }
    /** 设置开始时间。 */
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    /** 结束时间。 */
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    /** 设置结束时间。 */
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    /** 错误码。 */
    public String getErrorCode() { return errorCode; }
    /** 设置错误码。 */
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    /** 错误信息。 */
    public String getErrorMessage() { return errorMessage; }
    /** 设置错误信息。 */
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    /** 更新时间。 */
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    /** 设置更新时间。 */
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
