/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web;

import com.maas.basemodel.adapter.ws.RuntimeSession;
import com.maas.basemodel.adapter.ws.RuntimeSessionRegistry;
import com.maas.basemodel.adapter.web.dto.RuntimeNodeResponse;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 运行时节点查询（只读，M0 排障）。
 *
 * <p>分层：adapter/web。用于确认“是否有在线 puller”，不强制前端对接。</p>
 */
@Tag(name = "运行时节点", description = "查询在线的运行时组件节点（排障）")
@RestController
@RequestMapping("/api/v1/runtime")
public class RuntimeNodeController {

    private final RuntimeSessionRegistry registry;

    public RuntimeNodeController(RuntimeSessionRegistry registry) {
        this.registry = registry;
    }

    /**
     * 查询已注册的运行时节点。
     *
     * @param runtimeType 可选，按运行时类型过滤（如 model-puller）
     * @return 节点列表
     */
    @Operation(summary = "查询在线运行时节点", description = "只读；返回 nodeId/runtimeType/status/心跳时间")
    @GetMapping("/nodes")
    public Result<List<RuntimeNodeResponse>> nodes(
            @Parameter(description = "运行时类型，如 model-puller")
            @RequestParam(required = false) String runtimeType) {
        List<RuntimeNodeResponse> nodes = registry.all().stream()
                .filter(session -> runtimeType == null || runtimeType.isBlank()
                        || runtimeType.equals(session.getRuntimeType().wireName()))
                .map(this::toResponse)
                .toList();
        return Result.ok(nodes);
    }

    /** 会话 → 响应。 */
    private RuntimeNodeResponse toResponse(RuntimeSession session) {
        return new RuntimeNodeResponse(
                session.getNodeId(),
                session.getRuntimeType() == null ? null : session.getRuntimeType().wireName(),
                session.getTenantId(),
                session.isAuthenticated(),
                toOffsetDateTime(session.getConnectedAt()),
                toOffsetDateTime(session.getLastHeartbeatAt()),
                session.getSandboxCapable(),
                session.getToolVersions(),
                session.activeTaskCount(),
                session.getRunningTaskIds());
    }

    /** epoch 毫秒 → OffsetDateTime(UTC)。 */
    private OffsetDateTime toOffsetDateTime(long epochMillis) {
        return Instant.ofEpochMilli(epochMillis).atOffset(ZoneOffset.UTC);
    }
}
