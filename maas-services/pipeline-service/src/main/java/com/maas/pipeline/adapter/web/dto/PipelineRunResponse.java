/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 流水线运行响应。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "流水线运行")
public record PipelineRunResponse(
        @Schema(description = "数据库 ID") Long id,
        @Schema(description = "运行 ID") String runId,
        @Schema(description = "名称") String name,
        @Schema(description = "路径类型") String pathType,
        @Schema(description = "模板") String templateKey,
        @Schema(description = "状态") String status,
        @Schema(description = "预检状态") String preflightStatus,
        @Schema(description = "预检快照 ID") Long preflightSnapshotId,
        @Schema(description = "当前阶段") String currentStage,
        @Schema(description = "基座 ID") Long baseModelId,
        @Schema(description = "数据集 ID") Long datasetId,
        @Schema(description = "制品 ID") Long artifactId,
        @Schema(description = "端点 ID") Long endpointId,
        @Schema(description = "配置 JSON") String configJson,
        @Schema(description = "成本归属部门") String departmentId,
        @Schema(description = "成本归属项目") String projectId,
        @Schema(description = "队列优先级") Integer priority,
        @Schema(description = "审批状态") String approvalStatus,
        @Schema(description = "审批备注") String approvalNote,
        @Schema(description = "审批人") Long approvedBy,
        @Schema(description = "审批时间") OffsetDateTime approvedAt,
        @Schema(description = "需要审批人数") Integer approvalRequired,
        @Schema(description = "已审批人数") Integer approvalApproved,
        @Schema(description = "当前审批层级") Integer approvalLevel,
        @Schema(description = "审批总层级") Integer approvalTotalLevels,
        @Schema(description = "预估成本 JSON") String costEstimateJson,
        @Schema(description = "实际成本 JSON") String costActualJson,
        @Schema(description = "创建人") Long createdBy,
        @Schema(description = "重试次数") Integer retryCount,
        @Schema(description = "重试上限") Integer maxRetry,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "开始时间") OffsetDateTime startedAt,
        @Schema(description = "结束时间") OffsetDateTime finishedAt,
        @Schema(description = "错误码") String errorCode,
        @Schema(description = "错误信息") String errorMessage,
        @Schema(description = "是否可重试") Boolean canRetry,
        @Schema(description = "剩余重试次数") Integer retryRemaining,
        @Schema(description = "是否可复制为新运行") Boolean canRerun,
        @Schema(description = "阶段列表（详情返回）") List<PipelineStageResponse> stages,
        @Schema(description = "关联资源摘要（详情返回）") List<PipelineResourceRef> resources) {
}
