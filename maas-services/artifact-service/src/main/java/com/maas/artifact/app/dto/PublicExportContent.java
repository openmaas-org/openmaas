package com.maas.artifact.app.dto;

/** 公开导出的 README 与平台元数据。 */
public record PublicExportContent(String readme, String metadataJson) {
}
