package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 创建/更新方案模板请求。 */
public record CompressionPlanTemplateCreateRequest(
        @NotBlank @Size(max = 64) String code,
        @NotBlank @Size(max = 128) String name,
        String description,
        @NotEmpty List<CompressionPlanCreateRequest.Step> steps,
        List<CompressionPlanCreateRequest.Edge> edges,
        JsonNode inputSchema) {
}
