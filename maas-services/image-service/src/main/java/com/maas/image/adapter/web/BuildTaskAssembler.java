package com.maas.image.adapter.web;

import com.maas.image.adapter.web.dto.BuildTaskResponse;
import com.maas.image.domain.entity.BuildTask;

/** 构建任务响应装配（供多控制器复用）。 */
public final class BuildTaskAssembler {

    private BuildTaskAssembler() {
    }

    /** 转换为响应。 */
    public static BuildTaskResponse toResponse(BuildTask t) {
        return toResponse(t, null, null, null);
    }

    /**
     * 转换为响应（含规约名/基础镜像等冗余展示字段）。
     *
     * @param specName    规约名（可空）
     * @param baseImage   基础镜像引用（可空）
     * @param baseImageId 基础镜像记录 ID（可空）
     */
    public static BuildTaskResponse toResponse(BuildTask t, String specName, String baseImage, Long baseImageId) {
        return new BuildTaskResponse(t.getId(), t.getSpecId(),
                t.getStatus() == null ? null : t.getStatus().wire(), t.getNodeId(), t.getProgress(), t.getPhase(),
                t.getImageRepository(), t.getImageDigest(), t.getImageSizeBytes(), t.getErrorCode(), t.getErrorMessage(),
                t.getRetryCount(), t.getMaxRetries(), t.getSubmittedAt(), t.getStartedAt(), t.getFinishedAt(),
                t.getBuilderName(), t.getBuilderHost(), t.getReason(), t.getErrorClass(), t.getNextRetryAt(),
                t.getSource(), t.getActor(), specName, baseImage, baseImageId);
    }
}
