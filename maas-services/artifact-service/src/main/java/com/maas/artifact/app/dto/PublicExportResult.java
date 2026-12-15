package com.maas.artifact.app.dto;

/** 公开导出结果。 */
public record PublicExportResult(String target, String readme, String metadataJson,
                                 Long publicationId, PublicPreflightResult preflight) {
}
