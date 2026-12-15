package com.maas.compress.adapter.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 从模板实例化方案。 */
public record CompressionPlanTemplateInstantiateRequest(
        @NotBlank @Size(max = 128) String name,
        Long sourceModelId,
        Long sourceArtifactId,
        Long calibrationDatasetId) {
}
