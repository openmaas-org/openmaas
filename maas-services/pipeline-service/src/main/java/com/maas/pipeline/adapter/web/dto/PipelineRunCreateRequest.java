/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 创建流水线运行请求。
 *
 * <p>分层：adapter/web。</p>
 *
 * @param name 可选名称
 * @param pathType 路径类型
 * @param templateKey 模板
 * @param baseModelId 基座 ID
 * @param datasetId 数据集 ID
 * @param artifactId 制品 ID
 * @param engine 推理引擎
 * @param nodeId 指定节点（仅管理员）
 * @param training 训练配置
 * @param deploy 部署配置
 */
@Schema(description = "创建流水线运行")
public record PipelineRunCreateRequest(
        @Schema(description = "名称；空则自动生成") @Size(max = 128) String name,
        @Schema(description = "路径类型") @NotBlank String pathType,
        @Schema(description = "模板键") String templateKey,
        @Schema(description = "基座模型 ID") Long baseModelId,
        @Schema(description = "数据集 ID") Long datasetId,
        @Schema(description = "模型制品 ID") Long artifactId,
        @Schema(description = "评测金标集 ID") Long evalSetId,
        @Schema(description = "推理引擎") String engine,
        @Schema(description = "指定节点 ID（仅管理员）") String nodeId,
        @Schema(description = "成本归属部门") String departmentId,
        @Schema(description = "成本归属项目") String projectId,
        @Schema(description = "队列优先级；越大越先执行（默认 0，范围 0-100）") Integer priority,
        @Schema(description = "是否需要审批") Boolean requiresApproval,
        @Schema(description = "训练配置") Map<String, Object> training,
        @Schema(description = "部署配置") Map<String, Object> deploy,
        @Schema(description = "评测配置") Map<String, Object> evaluation) {
}
