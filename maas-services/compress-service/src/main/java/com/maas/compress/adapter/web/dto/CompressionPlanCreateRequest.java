/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/** 线性压缩方案创建请求。 */
@Schema(description = "线性压缩方案创建请求")
public record CompressionPlanCreateRequest(
        @Schema(description = "方案名") @NotBlank @Size(max = 128) String name,
        @Schema(description = "模板 ID") @Size(max = 64) String templateId,
        @Schema(description = "源基模 ID") Long sourceModelId,
        @Schema(description = "源制品 ID") Long sourceArtifactId,
        @Schema(description = "校准集 ID") Long calibrationDatasetId,
        @Schema(description = "步骤（按线性顺序）") @NotEmpty List<@Valid Step> steps,
        @Schema(description = "依赖边；为空时按 steps 顺序生成线性边") List<@Valid Edge> edges,
        @Schema(description = "更新草稿时用于乐观锁的 revision") Integer revision,
        @Schema(description = "画布布局 {positions:{stepKey:{x,y}}}") JsonNode layout) {

    /** 兼容不带 layout 的调用。 */
    public CompressionPlanCreateRequest(String name, String templateId, Long sourceModelId,
                                        Long sourceArtifactId, Long calibrationDatasetId,
                                        List<Step> steps, List<Edge> edges, Integer revision) {
        this(name, templateId, sourceModelId, sourceArtifactId, calibrationDatasetId, steps,
                edges, revision, null);
    }

    /** 兼容旧线性请求。 */
    public CompressionPlanCreateRequest(String name, String templateId, Long sourceModelId,
                                        Long sourceArtifactId, Long calibrationDatasetId,
                                        List<Step> steps) {
        this(name, templateId, sourceModelId, sourceArtifactId, calibrationDatasetId, steps, List.of(), null);
    }

    /** 兼容带 edges 的调用。 */
    public CompressionPlanCreateRequest(String name, String templateId, Long sourceModelId,
                                        Long sourceArtifactId, Long calibrationDatasetId,
                                        List<Step> steps, List<Edge> edges) {
        this(name, templateId, sourceModelId, sourceArtifactId, calibrationDatasetId, steps, edges, null);
    }

    /** 方案步骤。 */
    @Schema(description = "方案步骤")
    public record Step(
            @Schema(description = "稳定步骤键") @NotBlank @Size(max = 64) String stepKey,
            @Schema(description = "步骤类型：TRANSFORM") @NotBlank String stepType,
            @Schema(description = "方法：gptq/awq/gguf/prune") String subtype,
            @Schema(description = "展示名") @Size(max = 128) String displayName,
            @Schema(description = "步骤参数") Map<String, Object> params) {
    }

    /** 步骤依赖边。 */
    @Schema(description = "步骤依赖边")
    public record Edge(
            @Schema(description = "上游步骤键") @NotBlank @Size(max = 64) String fromStepKey,
            @Schema(description = "下游步骤键") @NotBlank @Size(max = 64) String toStepKey,
            @Schema(description = "条件；首期只支持 always") @Size(max = 32) String condition) {
    }
}
