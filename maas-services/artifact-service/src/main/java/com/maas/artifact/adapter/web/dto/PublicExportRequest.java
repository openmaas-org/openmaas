package com.maas.artifact.adapter.web.dto;

import jakarta.validation.constraints.NotBlank;

/** 公开导出请求。 */
public record PublicExportRequest(@NotBlank String target, boolean acknowledgeWarnings) {
}
