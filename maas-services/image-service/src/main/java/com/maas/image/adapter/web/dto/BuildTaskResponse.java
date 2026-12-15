package com.maas.image.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 构建任务响应。 */
@Schema(description = "构建任务")
public record BuildTaskResponse(Long id, Long specId, String status, String nodeId, Integer progress,
                                String phase, String imageRepository, String imageDigest, Long imageSizeBytes,
                                String errorCode, String errorMessage, Integer retryCount, Integer maxRetries,
                                OffsetDateTime submittedAt, OffsetDateTime startedAt, OffsetDateTime finishedAt, String builderName,
                                String builderHost, String reason, String errorClass, OffsetDateTime nextRetryAt,
                                String source, String actor,
                                @Schema(description = "规约名（best-effort）") String specName,
                                @Schema(description = "基础镜像引用（best-effort）") String baseImage,
                                @Schema(description = "基础镜像记录 ID（用于详情跳转，best-effort）") Long baseImageId) {
}
