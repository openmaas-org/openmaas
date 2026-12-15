/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/** 组件实例视图。 */
@Schema(description = "组件实例视图")
public record NodeComponentResponse(
        @Schema(description = "组件业务标识") String componentId,
        @Schema(description = "节点业务标识") String nodeId,
        @Schema(description = "组件类型") String role,
        @Schema(description = "组件类型是否已被控制面识别（未知角色仍纳管，仅提示）") boolean roleKnown,
        @Schema(description = "实例名") String name,
        @Schema(description = "状态") String status,
        @Schema(description = "镜像") String image,
        @Schema(description = "标签") String tag,
        @Schema(description = "副本数") int replicas,
        @Schema(description = "端口") JsonNode ports,
        @Schema(description = "资源") JsonNode resources,
        @Schema(description = "环境变量") JsonNode env,
        @Schema(description = "容器 ID") String containerId,
        @Schema(description = "日志级别") String logLevel,
        @Schema(description = "错误信息") String errorMessage,
        @Schema(description = "部署时间") OffsetDateTime deployedAt,
        @Schema(description = "节点主机名") String nodeHostname,
        @Schema(description = "节点架构") String nodeArchitecture,
        @Schema(description = "镜像引用（含 tag）") String imageRef,
        @Schema(description = "创建时间") OffsetDateTime createdAt,
        @Schema(description = "更新时间") OffsetDateTime updatedAt,
        @Schema(description = "上一版本镜像") String prevImage,
        @Schema(description = "上一版本标签") String prevTag,
        @Schema(description = "挂载卷") JsonNode volumes,
        @Schema(description = "重启策略") String restartPolicy,
        @Schema(description = "运行镜像 digest") String imageDigest,
        @Schema(description = "运行镜像平台") String imagePlatform,
        @Schema(description = "容器启动时间") OffsetDateTime lastStartedAt,
        @Schema(description = "健康状态") String health,
        @Schema(description = "组件形态：service/job") String kind,
        @Schema(description = "作业对应的训练任务 ID；非作业为空") String jobId,
        @Schema(description = "是否平台预置组件") boolean builtin,
        @Schema(description = "所属节点状态") String nodeStatus,
        @Schema(description = "所属节点是否禁用") boolean nodeDisabled,
        @Schema(description = "归档时间；非空表示仅保留历史记录") OffsetDateTime archivedAt,
        @Schema(description = "当前可执行动作（服务端状态机 + 节点可用性）") List<String> allowedActions) {
}
