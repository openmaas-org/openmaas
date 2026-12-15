/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.entity.ImageGenTaskSnapshot;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * 图像生成过程快照响应。
 *
 * <p>分层：adapter/web。不暴露 MinIO 桶/对象 key，图片统一走代理接口。</p>
 */
@Schema(description = "图像生成过程快照")
public record ImageGenSnapshotResponse(
        @Schema(description = "快照 ID") Long id,
        @Schema(description = "任务 ID") Long taskId,
        @Schema(description = "采样步") Integer step,
        @Schema(description = "总采样步数") Integer totalSteps,
        @Schema(description = "PNG sha256") String checksum,
        @Schema(description = "PNG 字节数") Long sizeBytes,
        @Schema(description = "触发方式") String triggerType,
        @Schema(description = "创建时间") OffsetDateTime createdAt) {

    /** domain → response。 */
    public static ImageGenSnapshotResponse from(ImageGenTaskSnapshot snapshot) {
        return new ImageGenSnapshotResponse(
                snapshot.getId(), snapshot.getTaskId(), snapshot.getStep(),
                snapshot.getTotalSteps(), snapshot.getChecksum(), snapshot.getSizeBytes(),
                snapshot.getTriggerType(), snapshot.getCreatedAt());
    }
}
