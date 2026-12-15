/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.scheduler.app.service.GpuEventService;
import com.maas.scheduler.app.service.GpuIngestService;
import com.maas.scheduler.app.service.GpuLeaseService;
import com.maas.scheduler.app.service.GpuQueryService;
import com.maas.scheduler.app.service.GpuWorkerStatsService;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * GPU 内部摄入接口（集群内，供各 runtime-hub 转发 NODE_STATUS.tasks）。
 *
 * <p>分层：adapter/web。仅集群内网可达；不对外暴露（网关不路由 /internal/**）。</p>
 */
@Tag(name = "GPU 内部摄入", description = "供 runtime-hub 转发节点/任务占用（M1）")
@RestController
@RequestMapping("/internal/gpu")
public class GpuInternalController {

    private final GpuIngestService ingestService;
    private final GpuQueryService queryService;
    private final GpuEventService eventService;
    private final GpuWorkerStatsService workerStatsService;
    private final GpuLeaseService leaseService;

    public GpuInternalController(GpuIngestService ingestService,
                                 GpuQueryService queryService,
                                 GpuEventService eventService,
                                 GpuWorkerStatsService workerStatsService,
                                 GpuLeaseService leaseService) {
        this.ingestService = ingestService;
        this.queryService = queryService;
        this.eventService = eventService;
        this.workerStatsService = workerStatsService;
        this.leaseService = leaseService;
    }

    /**
     * 集群 GPU 最新快照（集群内只读）。
     *
     * @return 节点与卡列表
     */
    @Operation(summary = "GPU 最新快照（内部）")
    @GetMapping("/latest")
    public Result<List<GpuResponses.NodeView>> latest() {
        return Result.ok(queryService.latest());
    }

    /**
     * 转发 NODE_STATUS.tasks。
     *
     * @param request 节点、运行时类型与任务占用
     * @return 空结果
     */
    @Operation(summary = "转发 NODE_STATUS.tasks")
    @PostMapping("/node-status")
    public Result<Void> nodeStatus(@Valid @RequestBody NodeStatusRequest request) {
        ingestService.onNodeStatus(request.nodeId(), request.runtimeType(),
                request.tasks() == null ? List.of() : request.tasks());
        return Result.ok();
    }

    /**
     * NODE_STATUS.tasks 请求体。
     *
     * @param nodeId      节点 ID
     * @param runtimeType 运行时类型（wire）
     * @param tasks       任务占用列表
     */
    public record NodeStatusRequest(
            @NotBlank String nodeId,
            @NotBlank String runtimeType,
            @NotNull List<com.maas.common.runtime.ws.WsPayloads.GpuTaskUsage> tasks) {
    }
    /**
     * 写入 runtime 事件（guard/idle/cache）。
     *
     * @param request 事件
     * @return 空结果
     */
    @Operation(summary = "写入 GPU runtime 事件（内部）")
    @PostMapping("/events")
    public Result<Void> event(@Valid @RequestBody EventRequest request) {
        long tenantId = com.maas.common.core.tenant.TenantContext.getTenantId();
        eventService.record(tenantId, request.type(), request.phase(), request.leaseId(),
                request.correlationId(), request.taskId(), request.workerId(),
                request.nodeId(), request.deviceIndex(), request.actor(),
                request.reason(), request.detail());
        if ("resident_unloaded".equals(request.type()) && request.leaseId() != null) {
            leaseService.confirmRuntimeRelease(tenantId, request.leaseId(), request.reason());
        }
        return Result.ok();
    }

    /**
     * 上报 worker 可观测性快照。
     *
     * @param request 快照
     * @return 空结果
     */
    @Operation(summary = "上报 GPU worker 可观测性快照（内部）")
    @PostMapping("/worker-stats")
    public Result<Void> workerStats(@Valid @RequestBody WorkerStatsRequest request) {
        workerStatsService.upsert(com.maas.common.core.tenant.TenantContext.getTenantId(),
                request.nodeId(), request.workerId(), request.residentEndpoints(),
                request.cacheHits(), request.cacheMisses(), request.cacheEvictions(),
                request.idleUnloads(), request.guardUnloads());
        return Result.ok();
    }

    /**
     * 事件请求体。
     *
     * @param type          事件类型
     * @param nodeId        节点
     * @param deviceIndex   卡序号，可空
     * @param actor         操作者
     * @param reason        原因
     * @param detail        详情
     * @param phase         租约时间线阶段，可空
     * @param leaseId       关联租约，可空
     * @param correlationId 关联 ID，可空
     * @param taskId        任务/端点 ID，可空
     * @param workerId      worker ID，可空
     */
    public record EventRequest(
            @NotBlank String type,
            @NotBlank String nodeId,
            Integer deviceIndex,
            String actor,
            String reason,
            java.util.Map<String, Object> detail,
            String phase,
            Long leaseId,
            String correlationId,
            String taskId,
            String workerId) {
    }

    /**
     * worker 快照请求体。
     *
     * @param nodeId            节点
     * @param workerId          worker 标识
     * @param residentEndpoints 驻留 endpoint 数
     * @param cacheHits         缓存命中
     * @param cacheMisses       缓存未命中
     * @param cacheEvictions    缓存淘汰
     * @param idleUnloads       空闲卸载
     * @param guardUnloads      guard 卸载
     */
    public record WorkerStatsRequest(
            @NotBlank String nodeId,
            String workerId,
            int residentEndpoints,
            long cacheHits,
            long cacheMisses,
            long cacheEvictions,
            long idleUnloads,
            long guardUnloads) {
    }

}
