/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web;

import com.maas.basemodel.adapter.web.dto.BaseModelResponse;
import com.maas.basemodel.adapter.web.dto.ModelPullTaskResponse;
import com.maas.basemodel.app.dto.BaseModelWithLatest;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.vo.AssetSummary;

/**
 * Web 层装配器：领域对象 → 响应 DTO。
 *
 * <p>分层：adapter/web。</p>
 */
public final class BaseModelWebAssembler {

    private BaseModelWebAssembler() {
    }

    /**
     * 基模 + 最近任务 → 响应。
     *
     * @param view     组合视图
     * @param tenantId 当前请求租户 ID（domain 不感知租户，由 adapter 补充）
     * @return 响应 DTO
     */
    public static BaseModelResponse toResponse(BaseModelWithLatest view, long tenantId) {
        return toResponse(view, tenantId, null);
    }

    /**
     * 基模 + 最近任务 + 变体汇总 → 响应。
     *
     * @param view     组合视图
     * @param tenantId 当前请求租户 ID
     * @param summary  变体资产汇总，可空
     * @return 响应 DTO
     */
    public static BaseModelResponse toResponse(BaseModelWithLatest view, long tenantId,
                                               AssetSummary summary) {
        return toResponse(view, tenantId, summary, null, null);
    }

    /**
     * 基模 + 最近任务 + 资产汇总 + 变体大小范围 → 响应。
     *
     * @param view          组合视图
     * @param tenantId      租户 ID
     * @param summary       资产汇总，可空
     * @param variantSizeMin 变体大小下限（可空）
     * @param variantSizeMax 变体大小上限（可空）
     * @return 响应 DTO
     */
    public static BaseModelResponse toResponse(BaseModelWithLatest view, long tenantId,
                                               AssetSummary summary, Long variantSizeMin, Long variantSizeMax) {
        BaseModel model = view.model();
        return new BaseModelResponse(
                model.getId(), tenantId, model.getName(), model.getFamily(), model.getProvider(),
                model.getParameterScale(), model.getParameterCount(), model.getLicenseType(),
                model.getLicenseCommercialOk(), model.getContextLength(),
                model.getNumLayers(), model.getNumKvHeads(), model.getHeadDim(), model.getHiddenSize(),
                model.getTokenizer(),
                model.getChatTemplate(), model.getQuantFormat(), model.getQuantBits(), model.getWeightFormat(),
                model.getModelUri(), model.getSizeBytes(), model.getChecksum(), model.getSource(),
                model.getSourceRepoId(), model.getSourceRevision(), model.getMirrorEndpoint(),
                model.getTags(), model.getStatus() == null ? null : model.getStatus().wire(),
                model.getDescription(), model.getCreatedAt(), model.getUpdatedAt(),
                toLatest(view.latestTask()), summary,
                model.getModality(), model.getTaskType(), model.getRequiresProcessor(), variantSizeMin, variantSizeMax);
    }

    /**
     * 拉取任务 → 响应。
     *
     * @param task 任务
     * @return 响应 DTO
     */
    public static ModelPullTaskResponse toTaskResponse(ModelPullTask task) {
        return toTaskResponse(task, null);
    }

    /**
     * 任务 → 响应（带基模名称）。
     *
     * @param task      拉取任务
     * @param modelName 基模名称，可空
     * @return 响应 DTO
     */
    public static ModelPullTaskResponse toTaskResponse(ModelPullTask task, String modelName) {
        return new ModelPullTaskResponse(
                task.getId(), task.getBaseModelId(), modelName, task.getSource(), task.getRepoId(),
                task.getRevision(), task.getMirrorEndpoint(),
                task.getStatus() == null ? null : task.getStatus().wire(),
                task.getProgress(), task.getTotalBytes(), task.getDownloadedBytes(),
                task.getReusedBytes(),
                task.getTotalFiles(), task.getCompletedFiles(), task.getOutputUri(),
                task.getFilesJson(), task.getExcludePatterns(),
                task.getErrorMessage(), task.getStartedAt(), task.getFinishedAt(),
                task.getRetryCount(), task.getCreatedAt());
    }

    /** 最近任务 → 摘要。 */
    private static BaseModelResponse.LatestPullTask toLatest(ModelPullTask task) {
        if (task == null) {
            return null;
        }
        return new BaseModelResponse.LatestPullTask(
                task.getId(), task.getStatus() == null ? null : task.getStatus().wire(),
                task.getProgress(), task.getDownloadedBytes(), task.getTotalBytes(),
                task.getReusedBytes(),
                task.getCompletedFiles(), task.getTotalFiles(),
                task.getStartedAt(), task.getErrorMessage(), task.getFinishedAt(), task.getRetryCount());
    }
}
