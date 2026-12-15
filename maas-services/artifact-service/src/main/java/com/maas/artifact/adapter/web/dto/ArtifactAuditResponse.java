package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 制品操作审计响应。 */
@Schema(description = "制品操作审计")
public record ArtifactAuditResponse(
        @Schema(description = "审计 ID") Long id,
        @Schema(description = "动作") String action,
        @Schema(description = "变更前阶段") String fromStage,
        @Schema(description = "变更后阶段") String toStage,
        @Schema(description = "变更前状态") String fromStatus,
        @Schema(description = "变更后状态") String toStatus,
        @Schema(description = "操作人") String actor,
        @Schema(description = "补充信息 JSON") String detailJson,
        @Schema(description = "操作时间") OffsetDateTime createdAt) {
}
