/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.converter;

import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.vo.ImageGenStatus;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskPO;

/**
 * 图像生成任务 PO ↔ domain 转换。
 *
 * <p>分层：infrastructure。</p>
 */
public final class ImageGenTaskConverter {

    private ImageGenTaskConverter() {
    }

    /** PO → domain。 */
    public static ImageGenTask toDomain(ImageGenTaskPO po) {
        if (po == null) {
            return null;
        }
        ImageGenTask task = new ImageGenTask();
        task.setId(po.getId());
        task.setTenantId(po.getTenantId());
        task.setIdempotencyKey(po.getIdempotencyKey());
        task.setStatus(po.getStatus() == null ? null : ImageGenStatus.fromWire(po.getStatus()));
        task.setPriority(po.getPriority() == null ? 0 : po.getPriority());
        task.setModelId(po.getModelId());
        task.setBaseModelId(po.getBaseModelId());
        task.setVariantId(po.getVariantId());
        task.setAdapterArtifactId(po.getAdapterArtifactId());
        task.setBaseModelUri(po.getBaseModelUri());
        task.setBaseDigest(po.getBaseDigest());
        task.setAdapterUri(po.getAdapterUri());
        task.setAdapterDigest(po.getAdapterDigest());
        task.setPrompt(po.getPrompt());
        task.setNegativePrompt(po.getNegativePrompt());
        task.setWidth(po.getWidth() == null ? 0 : po.getWidth());
        task.setHeight(po.getHeight() == null ? 0 : po.getHeight());
        task.setSteps(po.getSteps() == null ? 0 : po.getSteps());
        task.setCfg(po.getCfg() == null ? 0 : po.getCfg());
        task.setSeed(po.getSeed());
        task.setScheduler(po.getScheduler());
        task.setCreatedBy(po.getCreatedBy());
        task.setCreatedByName(po.getCreatedByName());
        task.setAttempts(po.getAttempts() == null ? 0 : po.getAttempts());
        task.setMaxAttempts(po.getMaxAttempts() == null ? 1 : po.getMaxAttempts());
        task.setLeaseUntil(po.getLeaseUntil());
        task.setWorkerId(po.getWorkerId());
        task.setWorkerBootId(po.getWorkerBootId());
        task.setLeaseToken(po.getLeaseToken());
        task.setRecoveryCount(po.getRecoveryCount() == null ? 0 : po.getRecoveryCount());
        task.setRecoveryPriority(po.getRecoveryPriority() == null ? 0 : po.getRecoveryPriority());
        task.setErrorCode(po.getErrorCode());
        task.setErrorMessage(po.getErrorMessage());
        task.setOutputBucket(po.getOutputBucket());
        task.setOutputKey(po.getOutputKey());
        task.setProgress(po.getProgress() == null ? 0 : po.getProgress());
        task.setPhase(po.getPhase());
        task.setCurrentStep(po.getCurrentStep());
        task.setTotalSteps(po.getTotalSteps());
        task.setEtaSeconds(po.getEtaSeconds());
        task.setSnapshotEnabled(Boolean.TRUE.equals(po.getSnapshotEnabled()));
        task.setSnapshotIntervalSteps(po.getSnapshotIntervalSteps());
        task.setSnapshotMaxCount(po.getSnapshotMaxCount() == null ? 12 : po.getSnapshotMaxCount());
        task.setSnapshotCount(po.getSnapshotCount() == null ? 0 : po.getSnapshotCount());
        task.setLatestSnapshotId(po.getLatestSnapshotId());
        task.setLatestSnapshotStep(po.getLatestSnapshotStep());
        task.setLatestSnapshotKey(po.getLatestSnapshotKey());
        task.setCancelRequestedAt(po.getCancelRequestedAt());
        task.setHiddenAt(po.getHiddenAt());
        task.setHiddenBy(po.getHiddenBy());
        task.setFavorite(Boolean.TRUE.equals(po.getFavorite()));
        task.setRetryOfTaskId(po.getRetryOfTaskId());
        task.setCreatedAt(po.getCreatedAt());
        task.setStartedAt(po.getStartedAt());
        task.setFinishedAt(po.getFinishedAt());
        task.setUpdatedAt(po.getUpdatedAt());
        return task;
    }

    /** domain → PO。 */
    public static ImageGenTaskPO toPO(ImageGenTask task) {
        if (task == null) {
            return null;
        }
        ImageGenTaskPO po = new ImageGenTaskPO();
        po.setId(task.getId());
        po.setTenantId(task.getTenantId());
        po.setIdempotencyKey(task.getIdempotencyKey());
        po.setStatus(task.getStatus() == null ? null : task.getStatus().wire());
        po.setPriority(task.getPriority());
        po.setModelId(task.getModelId());
        po.setBaseModelId(task.getBaseModelId());
        po.setVariantId(task.getVariantId());
        po.setAdapterArtifactId(task.getAdapterArtifactId());
        po.setBaseModelUri(task.getBaseModelUri());
        po.setBaseDigest(task.getBaseDigest());
        po.setAdapterUri(task.getAdapterUri());
        po.setAdapterDigest(task.getAdapterDigest());
        po.setPrompt(task.getPrompt());
        po.setNegativePrompt(task.getNegativePrompt());
        po.setWidth(task.getWidth());
        po.setHeight(task.getHeight());
        po.setSteps(task.getSteps());
        po.setCfg(task.getCfg());
        po.setSeed(task.getSeed());
        po.setScheduler(task.getScheduler());
        po.setCreatedBy(task.getCreatedBy());
        po.setCreatedByName(task.getCreatedByName());
        po.setAttempts(task.getAttempts());
        po.setMaxAttempts(task.getMaxAttempts());
        po.setLeaseUntil(task.getLeaseUntil());
        po.setWorkerId(task.getWorkerId());
        po.setWorkerBootId(task.getWorkerBootId());
        po.setLeaseToken(task.getLeaseToken());
        po.setRecoveryCount(task.getRecoveryCount());
        po.setRecoveryPriority(task.getRecoveryPriority());
        po.setErrorCode(task.getErrorCode());
        po.setErrorMessage(task.getErrorMessage());
        po.setOutputBucket(task.getOutputBucket());
        po.setOutputKey(task.getOutputKey());
        po.setProgress(task.getProgress());
        po.setPhase(task.getPhase());
        po.setCurrentStep(task.getCurrentStep());
        po.setTotalSteps(task.getTotalSteps());
        po.setEtaSeconds(task.getEtaSeconds());
        po.setSnapshotEnabled(task.isSnapshotEnabled());
        po.setSnapshotIntervalSteps(task.getSnapshotIntervalSteps());
        po.setSnapshotMaxCount(task.getSnapshotMaxCount());
        po.setSnapshotCount(task.getSnapshotCount());
        po.setLatestSnapshotId(task.getLatestSnapshotId());
        po.setLatestSnapshotStep(task.getLatestSnapshotStep());
        po.setLatestSnapshotKey(task.getLatestSnapshotKey());
        po.setCancelRequestedAt(task.getCancelRequestedAt());
        po.setHiddenAt(task.getHiddenAt());
        po.setHiddenBy(task.getHiddenBy());
        po.setFavorite(task.isFavorite());
        po.setRetryOfTaskId(task.getRetryOfTaskId());
        po.setCreatedAt(task.getCreatedAt());
        po.setUpdatedAt(task.getUpdatedAt());
        po.setStartedAt(task.getStartedAt());
        po.setFinishedAt(task.getFinishedAt());
        return po;
    }
}
