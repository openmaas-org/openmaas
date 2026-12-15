/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.node.app.service.NodeRegistryService;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 节点视图。 */
@Schema(description = "节点视图")
public record NodeResponse(
        @Schema(description = "节点业务标识") String nodeId,
        @Schema(description = "主机名") String hostname,
        @Schema(description = "IP") String ipAddress,
        @Schema(description = "CPU 架构（归一化，如 amd64/arm64）") String architecture,
        @Schema(description = "状态") String status,
        @Schema(description = "agent 版本") String agentVersion,
        @Schema(description = "agent 镜像引用") String agentImage,
        @Schema(description = "agent 镜像摘要") String agentDigest,
        @Schema(description = "agent 版本更新时间") OffsetDateTime agentUpdatedAt,
        @Schema(description = "是否有可用更新") boolean updateAvailable,
        @Schema(description = "更新对比（当前/目标：镜像/版本/摘要）")
        NodeRegistryService.AgentUpdateInfo agentUpdate,
        @Schema(description = "GPU 厂商") String vendor,
        @Schema(description = "GPU 卡数") int gpuCount,
        @Schema(description = "组件数") int componentCount,
        @Schema(description = "是否禁用") boolean disabled,
        @Schema(description = "环境快照") JsonNode env,
        @Schema(description = "硬件能力快照（hardware-capability schema v1）") JsonNode capability,
        @Schema(description = "最后心跳") OffsetDateTime lastHeartbeatAt,
        @Schema(description = "注册时间") OffsetDateTime registeredAt) {
}
