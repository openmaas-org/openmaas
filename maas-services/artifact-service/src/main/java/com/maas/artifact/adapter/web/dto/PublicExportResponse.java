package com.maas.artifact.adapter.web.dto;

/** 公开导出结果。 */
public record PublicExportResponse(String target, String readme, String metadataJson,
                                   Long publicationId, PublicPreflightResponse preflight) {
}
