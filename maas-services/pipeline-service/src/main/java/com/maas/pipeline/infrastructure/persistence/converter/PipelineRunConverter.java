/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.converter;

import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.vo.PipelinePathType;
import com.maas.pipeline.domain.vo.PipelineRunStatus;
import com.maas.pipeline.domain.vo.PreflightStatus;
import com.maas.pipeline.infrastructure.persistence.po.PipelineRunPO;

import java.time.OffsetDateTime;

/**
 * 流水线运行转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class PipelineRunConverter {

    private PipelineRunConverter() {
    }

    /** 转 PO。 */
    public static PipelineRunPO toPO(PipelineRun source) {
        PipelineRunPO po = new PipelineRunPO();
        po.setId(source.getId());
        po.setTenantId(source.getTenantId());
        po.setRunId(source.getRunId());
        po.setName(source.getName());
        po.setPathType(source.getPathType() == null ? null : source.getPathType().wire());
        po.setTemplateKey(source.getTemplateKey());
        po.setStatus(source.getStatus() == null ? null : source.getStatus().wire());
        po.setPreflightStatus(source.getPreflightStatus() == null ? null : source.getPreflightStatus().wire());
        po.setPreflightSnapshotId(source.getPreflightSnapshotId());
        po.setCurrentStage(source.getCurrentStage());
        po.setBaseModelId(source.getBaseModelId());
        po.setDatasetId(source.getDatasetId());
        po.setArtifactId(source.getArtifactId());
        po.setEndpointId(source.getEndpointId());
        po.setConfigJson(source.getConfigJson());
        po.setDepartmentId(source.getDepartmentId());
        po.setProjectId(source.getProjectId());
        po.setApprovalStatus(source.getApprovalStatus());
        po.setApprovalNote(source.getApprovalNote());
        po.setApprovedBy(source.getApprovedBy());
        po.setApprovedAt(source.getApprovedAt());
        po.setApprovalRequired(source.getApprovalRequired());
        po.setApprovalApproved(source.getApprovalApproved());
        po.setApprovalLevel(source.getApprovalLevel());
        po.setApprovalTotalLevels(source.getApprovalTotalLevels());
        po.setApprovalLevelsJson(source.getApprovalLevelsJson());
        po.setApprovalTimeoutNotified(source.isApprovalTimeoutNotified());
        po.setCostEstimateJson(source.getCostEstimateJson());
        po.setCostActualJson(source.getCostActualJson());
        po.setCreatedBy(source.getCreatedBy());
        po.setRetryCount(source.getRetryCount());
        po.setMaxRetry(source.getMaxRetry());
        po.setLeaseAttempt(source.getLeaseAttempt());
        po.setMaxLeaseAttempts(source.getMaxLeaseAttempts());
        po.setCancelRequested(source.isCancelRequested());
        po.setPriority(source.getPriority());
        po.setAvailableAt(source.getAvailableAt());
        po.setLeaseOwner(source.getLeaseOwner());
        po.setLeaseUntil(source.getLeaseUntil());
        po.setHeartbeatAt(source.getHeartbeatAt());
        po.setStartedAt(source.getStartedAt());
        po.setFinishedAt(source.getFinishedAt());
        po.setErrorCode(source.getErrorCode());
        po.setErrorMessage(source.getErrorMessage());
        po.setVersion(source.getVersion());
        po.setCreatedAt(source.getCreatedAt());
        po.setUpdatedAt(OffsetDateTime.now());
        return po;
    }

    /** 转领域。 */
    public static PipelineRun toDomain(PipelineRunPO po) {
        if (po == null) {
            return null;
        }
        PipelineRun target = new PipelineRun();
        target.setId(po.getId());
        target.setTenantId(po.getTenantId());
        target.setRunId(po.getRunId());
        target.setName(po.getName());
        target.setPathType(po.getPathType() == null ? null : PipelinePathType.fromWire(po.getPathType()));
        target.setTemplateKey(po.getTemplateKey());
        target.setStatus(po.getStatus() == null ? null : PipelineRunStatus.fromWire(po.getStatus()));
        target.setPreflightStatus(po.getPreflightStatus() == null ? null
                : PreflightStatus.fromWire(po.getPreflightStatus()));
        target.setPreflightSnapshotId(po.getPreflightSnapshotId());
        target.setCurrentStage(po.getCurrentStage());
        target.setBaseModelId(po.getBaseModelId());
        target.setDatasetId(po.getDatasetId());
        target.setArtifactId(po.getArtifactId());
        target.setEndpointId(po.getEndpointId());
        target.setConfigJson(po.getConfigJson());
        target.setDepartmentId(po.getDepartmentId());
        target.setProjectId(po.getProjectId());
        target.setApprovalStatus(po.getApprovalStatus());
        target.setApprovalNote(po.getApprovalNote());
        target.setApprovedBy(po.getApprovedBy());
        target.setApprovedAt(po.getApprovedAt());
        target.setApprovalRequired(po.getApprovalRequired());
        target.setApprovalApproved(po.getApprovalApproved());
        target.setApprovalLevel(po.getApprovalLevel());
        target.setApprovalTotalLevels(po.getApprovalTotalLevels());
        target.setApprovalLevelsJson(po.getApprovalLevelsJson());
        target.setApprovalTimeoutNotified(po.isApprovalTimeoutNotified());
        target.setCostEstimateJson(po.getCostEstimateJson());
        target.setCostActualJson(po.getCostActualJson());
        target.setCreatedBy(po.getCreatedBy());
        target.setRetryCount(po.getRetryCount() == null ? 0 : po.getRetryCount());
        target.setMaxRetry(po.getMaxRetry() == null ? 3 : po.getMaxRetry());
        target.setLeaseAttempt(po.getLeaseAttempt() == null ? 0 : po.getLeaseAttempt());
        target.setMaxLeaseAttempts(po.getMaxLeaseAttempts() == null ? 10 : po.getMaxLeaseAttempts());
        target.setCancelRequested(Boolean.TRUE.equals(po.getCancelRequested()));
        target.setPriority(po.getPriority() == null ? 0 : po.getPriority());
        target.setAvailableAt(po.getAvailableAt());
        target.setLeaseOwner(po.getLeaseOwner());
        target.setLeaseUntil(po.getLeaseUntil());
        target.setHeartbeatAt(po.getHeartbeatAt());
        target.setStartedAt(po.getStartedAt());
        target.setFinishedAt(po.getFinishedAt());
        target.setErrorCode(po.getErrorCode());
        target.setErrorMessage(po.getErrorMessage());
        target.setVersion(po.getVersion());
        target.setCreatedAt(po.getCreatedAt());
        target.setUpdatedAt(po.getUpdatedAt());
        return target;
    }
}
