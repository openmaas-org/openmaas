/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.basemodel.infrastructure.persistence.po.ModelPullTaskPO;

/**
 * 拉取任务领域对象与持久化对象互转。
 *
 * <p>分层：infrastructure。</p>
 */
public final class ModelPullTaskConverter {

    private ModelPullTaskConverter() {
    }

    /**
     * PO → 领域对象。
     *
     * @param po 持久化对象
     * @return 领域对象，po 为 null 时返回 null
     */
    public static ModelPullTask toDomain(ModelPullTaskPO po) {
        if (po == null) {
            return null;
        }
        ModelPullTask task = new ModelPullTask();
        task.setId(po.getId());
        task.setBaseModelId(po.getBaseModelId());
        task.setSource(po.getSource());
        task.setRepoId(po.getRepoId());
        task.setRevision(po.getRevision());
        task.setMirrorEndpoint(po.getMirrorEndpoint());
        task.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> PullStatus.fromWire(po.getStatus())));
        task.setProgress(po.getProgress());
        task.setTotalBytes(po.getTotalBytes());
        task.setDownloadedBytes(po.getDownloadedBytes());
        task.setReusedBytes(po.getReusedBytes());
        task.setTotalFiles(po.getTotalFiles());
        task.setCompletedFiles(po.getCompletedFiles());
        task.setOutputUri(po.getOutputUri());
        task.setFilesJson(po.getFilesJson());
        task.setExcludePatterns(po.getExcludePatterns());
        task.setErrorMessage(po.getErrorMessage());
        task.setStartedAt(po.getStartedAt());
        task.setFinishedAt(po.getFinishedAt());
        task.setCreatedAt(po.getCreatedAt());
        task.setUpdatedAt(po.getUpdatedAt());
        task.setRetryCount(po.getRetryCount());
        task.setVersion(po.getVersion());
        return task;
    }

    /**
     * 领域对象 → PO。
     *
     * @param task 领域对象
     * @return 持久化对象
     */
    public static ModelPullTaskPO toPO(ModelPullTask task) {
        ModelPullTaskPO po = new ModelPullTaskPO();
        po.setId(task.getId());
        po.setBaseModelId(task.getBaseModelId());
        po.setSource(task.getSource());
        po.setRepoId(task.getRepoId());
        po.setRevision(task.getRevision());
        po.setMirrorEndpoint(task.getMirrorEndpoint());
        po.setStatus(task.getStatus() == null ? null : task.getStatus().wire());
        po.setProgress(task.getProgress());
        po.setTotalBytes(task.getTotalBytes());
        po.setDownloadedBytes(task.getDownloadedBytes());
        po.setReusedBytes(task.getReusedBytes());
        po.setTotalFiles(task.getTotalFiles());
        po.setCompletedFiles(task.getCompletedFiles());
        po.setOutputUri(task.getOutputUri());
        po.setFilesJson(task.getFilesJson());
        po.setExcludePatterns(task.getExcludePatterns());
        po.setErrorMessage(task.getErrorMessage());
        po.setStartedAt(task.getStartedAt());
        po.setFinishedAt(task.getFinishedAt());
        po.setRetryCount(task.getRetryCount() == null ? 0 : task.getRetryCount());
        return po;
    }
}
