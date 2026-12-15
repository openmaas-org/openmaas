package com.maas.artifact.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 公开 Model Card 与发布状态。 */
@Schema(description = "公开 Model Card")
public record PublicModelCardResponse(
        @Schema(description = "公开卡 JSON 字符串") String publicCardJson,
        @Schema(description = "公开状态") String publicationStatus,
        @Schema(description = "最近导出目标") String publicationTarget,
        @Schema(description = "提交审批人") String submittedBy,
        @Schema(description = "提交审批时间") OffsetDateTime submittedAt,
        @Schema(description = "审批人") String reviewedBy,
        @Schema(description = "审批时间") OffsetDateTime reviewedAt,
        @Schema(description = "审批意见") String reviewNote,
        @Schema(description = "公开卡版本号") Integer version,
        @Schema(description = "发布时间") OffsetDateTime publishedAt) {
}
