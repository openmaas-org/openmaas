/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.entity;

import com.maas.pipeline.domain.statemachine.PipelineRunStateMachine;
import com.maas.pipeline.domain.vo.PipelinePathType;
import com.maas.pipeline.domain.vo.PipelineRunStatus;
import com.maas.pipeline.domain.vo.PreflightStatus;

import java.time.OffsetDateTime;

/**
 * 流水线运行聚合根。
 *
 * <p>分层：domain。状态流转必须经过本类方法。</p>
 */
public class PipelineRun {

    /** 数据库主键。 */
    private Long id;
    /** 租户 ID。 */
    private Long tenantId;
    /** 对外运行 ID（幂等键）。 */
    private String runId;
    /** 可读名称。 */
    private String name;
    /** 路径类型。 */
    private PipelinePathType pathType;
    /** 模板键。 */
    private String templateKey;
    /** 运行状态。 */
    private PipelineRunStatus status;
    /** 预检状态。 */
    private PreflightStatus preflightStatus;
    /** 预检快照 ID。 */
    private Long preflightSnapshotId;
    /** 当前阶段。 */
    private String currentStage;
    /** 基座 ID。 */
    private Long baseModelId;
    /** 数据集 ID。 */
    private Long datasetId;
    /** 制品 ID。 */
    private Long artifactId;
    /** 推理端点 ID。 */
    private Long endpointId;
    /** 配置 JSON。 */
    private String configJson;
    /** 成本归属部门。 */
    private String departmentId;
    /** 成本归属项目。 */
    private String projectId;
    /** 审批状态。 */
    private String approvalStatus;
    /** 审批备注。 */
    private String approvalNote;
    /** 审批人。 */
    private Long approvedBy;
    /** 审批时间。 */
    private OffsetDateTime approvedAt;
    /** 需要审批人数。 */
    private int approvalRequired;
    /** 已审批人数。 */
    private int approvalApproved;
    /** 当前审批层级。 */
    private int approvalLevel;
    /** 审批总层级。 */
    private int approvalTotalLevels;
    /** 审批层级快照 JSON。 */
    private String approvalLevelsJson;
    /** 审批超时提醒已发送。 */
    private boolean approvalTimeoutNotified;
    /** 预估成本 JSON。 */
    private String costEstimateJson;
    /** 实际成本 JSON。 */
    private String costActualJson;
    /** 创建人。 */
    private Long createdBy;
    /** 用户重试次数。 */
    private int retryCount;
    /** 用户重试上限。 */
    private int maxRetry;
    /** 租约接管次数。 */
    private int leaseAttempt;
    /** 租约接管上限。 */
    private int maxLeaseAttempts;
    /** 是否请求取消。 */
    private boolean cancelRequested;
    /** 优先级。 */
    private int priority;
    /** 可领取时间。 */
    private OffsetDateTime availableAt;
    /** 租约持有者。 */
    private String leaseOwner;
    /** 租约到期时间。 */
    private OffsetDateTime leaseUntil;
    /** 心跳时间。 */
    private OffsetDateTime heartbeatAt;
    /** 开始时间。 */
    private OffsetDateTime startedAt;
    /** 结束时间。 */
    private OffsetDateTime finishedAt;
    /** 错误码。 */
    private String errorCode;
    /** 错误信息。 */
    private String errorMessage;
    /** 乐观锁版本。 */
    private Long version;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;

    /** 记录预检快照。 */
    public void markPreflighted(PreflightStatus result, Long snapshotId) {
        if (status == PipelineRunStatus.DRAFT) {
            PipelineRunStateMachine.assertTransition(status, PipelineRunStatus.PREFLIGHTED);
            this.status = PipelineRunStatus.PREFLIGHTED;
        }
        this.preflightStatus = result;
        this.preflightSnapshotId = snapshotId;
    }

    /** 入队。 */
    public void markQueued() {
        PipelineRunStateMachine.assertTransition(status, PipelineRunStatus.QUEUED);
        this.status = PipelineRunStatus.QUEUED;
        this.availableAt = OffsetDateTime.now();
        this.cancelRequested = false;
        this.leaseOwner = null;
        this.leaseUntil = null;
        this.heartbeatAt = null;
        this.errorCode = null;
        this.errorMessage = null;
    }

    /** 执行器领取。 */
    public void markRunning(String owner, OffsetDateTime leaseUntil) {
        PipelineRunStateMachine.assertTransition(status, PipelineRunStatus.RUNNING);
        this.status = PipelineRunStatus.RUNNING;
        this.leaseOwner = owner;
        this.leaseUntil = leaseUntil;
        this.heartbeatAt = OffsetDateTime.now();
        this.leaseAttempt++;
        if (this.startedAt == null) {
            this.startedAt = OffsetDateTime.now();
        }
    }

    /** 续租。 */
    public void heartbeat(OffsetDateTime leaseUntil) {
        if (status == PipelineRunStatus.RUNNING) {
            this.heartbeatAt = OffsetDateTime.now();
            this.leaseUntil = leaseUntil;
        }
    }

    /** 标记成功。 */
    public void markSucceeded() {
        PipelineRunStateMachine.assertTransition(status, PipelineRunStatus.SUCCEEDED);
        this.status = PipelineRunStatus.SUCCEEDED;
        this.currentStage = null;
        this.errorCode = null;
        this.errorMessage = null;
        this.finishedAt = OffsetDateTime.now();
        this.leaseOwner = null;
        this.leaseUntil = null;
    }

    /** 标记失败。 */
    public void markFailed(String code, String message) {
        if (status == PipelineRunStatus.FAILED) {
            this.errorCode = code;
            this.errorMessage = message;
            return;
        }
        PipelineRunStateMachine.assertTransition(status, PipelineRunStatus.FAILED);
        this.status = PipelineRunStatus.FAILED;
        this.errorCode = code;
        this.errorMessage = message;
        this.finishedAt = OffsetDateTime.now();
        this.leaseOwner = null;
        this.leaseUntil = null;
    }

    /** 请求取消。 */
    public void requestCancel() {
        this.cancelRequested = true;
    }

    /** 标记取消。 */
    public void markCancelled() {
        PipelineRunStateMachine.assertTransition(status, PipelineRunStatus.CANCELLED);
        this.status = PipelineRunStatus.CANCELLED;
        this.cancelRequested = false;
        this.finishedAt = OffsetDateTime.now();
        this.leaseOwner = null;
        this.leaseUntil = null;
    }

    /** 是否允许启动。 */
    public boolean canStart() {
        return status == PipelineRunStatus.PREFLIGHTED
                && preflightStatus != PreflightStatus.BLOCK
                && preflightSnapshotId != null;
    }

    /** 是否可以重试。 */
    public boolean canRetry() {
        return status == PipelineRunStatus.FAILED && retryCount < maxRetry;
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
    /** 名称。 */
    public String getName() { return name; }
    /** 设置名称。 */
    public void setName(String name) { this.name = name; }
    /** 路径。 */
    public PipelinePathType getPathType() { return pathType; }
    /** 设置路径。 */
    public void setPathType(PipelinePathType pathType) { this.pathType = pathType; }
    /** 模板。 */
    public String getTemplateKey() { return templateKey; }
    /** 设置模板。 */
    public void setTemplateKey(String templateKey) { this.templateKey = templateKey; }
    /** 状态。 */
    public PipelineRunStatus getStatus() { return status; }
    /** 设置状态。 */
    public void setStatus(PipelineRunStatus status) { this.status = status; }
    /** 预检状态。 */
    public PreflightStatus getPreflightStatus() { return preflightStatus; }
    /** 设置预检状态。 */
    public void setPreflightStatus(PreflightStatus preflightStatus) { this.preflightStatus = preflightStatus; }
    /** 预检快照。 */
    public Long getPreflightSnapshotId() { return preflightSnapshotId; }
    /** 设置预检快照。 */
    public void setPreflightSnapshotId(Long preflightSnapshotId) { this.preflightSnapshotId = preflightSnapshotId; }
    /** 当前阶段。 */
    public String getCurrentStage() { return currentStage; }
    /** 设置当前阶段。 */
    public void setCurrentStage(String currentStage) { this.currentStage = currentStage; }
    /** 基座 ID。 */
    public Long getBaseModelId() { return baseModelId; }
    /** 设置基座 ID。 */
    public void setBaseModelId(Long baseModelId) { this.baseModelId = baseModelId; }
    /** 数据集 ID。 */
    public Long getDatasetId() { return datasetId; }
    /** 设置数据集 ID。 */
    public void setDatasetId(Long datasetId) { this.datasetId = datasetId; }
    /** 制品 ID。 */
    public Long getArtifactId() { return artifactId; }
    /** 设置制品 ID。 */
    public void setArtifactId(Long artifactId) { this.artifactId = artifactId; }
    /** 端点 ID。 */
    public Long getEndpointId() { return endpointId; }
    /** 设置端点 ID。 */
    public void setEndpointId(Long endpointId) { this.endpointId = endpointId; }
    /** 配置。 */
    public String getConfigJson() { return configJson; }
    /** 设置配置。 */
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    /** 部门。 */
    public String getDepartmentId() { return departmentId; }
    /** 设置部门。 */
    public void setDepartmentId(String departmentId) { this.departmentId = departmentId; }
    /** 项目。 */
    public String getProjectId() { return projectId; }
    /** 设置项目。 */
    public void setProjectId(String projectId) { this.projectId = projectId; }
    /** 审批状态。 */
    public String getApprovalStatus() { return approvalStatus; }
    /** 设置审批状态。 */
    public void setApprovalStatus(String approvalStatus) { this.approvalStatus = approvalStatus; }
    /** 审批备注。 */
    public String getApprovalNote() { return approvalNote; }
    /** 设置审批备注。 */
    public void setApprovalNote(String approvalNote) { this.approvalNote = approvalNote; }
    /** 审批人。 */
    public Long getApprovedBy() { return approvedBy; }
    /** 设置审批人。 */
    public void setApprovedBy(Long approvedBy) { this.approvedBy = approvedBy; }
    /** 审批时间。 */
    public OffsetDateTime getApprovedAt() { return approvedAt; }
    /** 设置审批时间。 */
    public void setApprovedAt(OffsetDateTime approvedAt) { this.approvedAt = approvedAt; }
    /** 需要审批人数。 */
    public int getApprovalRequired() { return approvalRequired; }
    /** 设置需要审批人数。 */
    public void setApprovalRequired(int approvalRequired) { this.approvalRequired = approvalRequired; }
    /** 已审批人数。 */
    public int getApprovalApproved() { return approvalApproved; }
    /** 设置已审批人数。 */
    public void setApprovalApproved(int approvalApproved) { this.approvalApproved = approvalApproved; }
    /** 当前层级。 */
    public int getApprovalLevel() { return approvalLevel; }
    /** 设置当前层级。 */
    public void setApprovalLevel(int approvalLevel) { this.approvalLevel = approvalLevel; }
    /** 总层级。 */
    public int getApprovalTotalLevels() { return approvalTotalLevels; }
    /** 设置总层级。 */
    public void setApprovalTotalLevels(int approvalTotalLevels) { this.approvalTotalLevels = approvalTotalLevels; }
    /** 层级快照。 */
    public String getApprovalLevelsJson() { return approvalLevelsJson; }
    /** 设置层级快照。 */
    public void setApprovalLevelsJson(String approvalLevelsJson) { this.approvalLevelsJson = approvalLevelsJson; }
    /** 超时提醒。 */
    public boolean isApprovalTimeoutNotified() { return approvalTimeoutNotified; }
    /** 设置超时提醒。 */
    public void setApprovalTimeoutNotified(boolean approvalTimeoutNotified) { this.approvalTimeoutNotified = approvalTimeoutNotified; }
    /** 预估成本。 */
    public String getCostEstimateJson() { return costEstimateJson; }
    /** 设置预估成本。 */
    public void setCostEstimateJson(String costEstimateJson) { this.costEstimateJson = costEstimateJson; }
    /** 实际成本。 */
    public String getCostActualJson() { return costActualJson; }
    /** 设置实际成本。 */
    public void setCostActualJson(String costActualJson) { this.costActualJson = costActualJson; }
    /** 创建人。 */
    public Long getCreatedBy() { return createdBy; }
    /** 设置创建人。 */
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    /** 重试次数。 */
    public int getRetryCount() { return retryCount; }
    /** 设置重试次数。 */
    public void setRetryCount(int retryCount) { this.retryCount = retryCount; }
    /** 重试上限。 */
    public int getMaxRetry() { return maxRetry; }
    /** 设置重试上限。 */
    public void setMaxRetry(int maxRetry) { this.maxRetry = maxRetry; }
    /** 租约接管次数。 */
    public int getLeaseAttempt() { return leaseAttempt; }
    /** 设置租约接管次数。 */
    public void setLeaseAttempt(int leaseAttempt) { this.leaseAttempt = leaseAttempt; }
    /** 租约接管上限。 */
    public int getMaxLeaseAttempts() { return maxLeaseAttempts; }
    /** 设置租约接管上限。 */
    public void setMaxLeaseAttempts(int maxLeaseAttempts) { this.maxLeaseAttempts = maxLeaseAttempts; }
    /** 是否请求取消。 */
    public boolean isCancelRequested() { return cancelRequested; }
    /** 设置取消请求。 */
    public void setCancelRequested(boolean cancelRequested) { this.cancelRequested = cancelRequested; }
    /** 优先级。 */
    public int getPriority() { return priority; }
    /** 设置优先级。 */
    public void setPriority(int priority) { this.priority = priority; }
    /** 可领取时间。 */
    public OffsetDateTime getAvailableAt() { return availableAt; }
    /** 设置可领取时间。 */
    public void setAvailableAt(OffsetDateTime availableAt) { this.availableAt = availableAt; }
    /** 租约持有者。 */
    public String getLeaseOwner() { return leaseOwner; }
    /** 设置租约持有者。 */
    public void setLeaseOwner(String leaseOwner) { this.leaseOwner = leaseOwner; }
    /** 租约到期。 */
    public OffsetDateTime getLeaseUntil() { return leaseUntil; }
    /** 设置租约到期。 */
    public void setLeaseUntil(OffsetDateTime leaseUntil) { this.leaseUntil = leaseUntil; }
    /** 心跳。 */
    public OffsetDateTime getHeartbeatAt() { return heartbeatAt; }
    /** 设置心跳。 */
    public void setHeartbeatAt(OffsetDateTime heartbeatAt) { this.heartbeatAt = heartbeatAt; }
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
    /** 版本。 */
    public Long getVersion() { return version; }
    /** 设置版本。 */
    public void setVersion(Long version) { this.version = version; }
    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    /** 更新时间。 */
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    /** 设置更新时间。 */
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
