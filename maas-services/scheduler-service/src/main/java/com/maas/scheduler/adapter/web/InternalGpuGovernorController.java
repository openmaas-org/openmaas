/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuGovernorStatusResponse;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.common.gpu.GpuLeaseRequest;
import com.maas.common.gpu.GpuLeaseResponse;
import com.maas.scheduler.adapter.web.dto.GpuQosDemandRequest;
import com.maas.scheduler.adapter.web.dto.GpuTaskContextRequest;
import com.maas.scheduler.app.service.GpuLeaseService;
import com.maas.scheduler.app.service.GpuQosDemandService;
import com.maas.scheduler.app.service.GpuTaskContextService;
import com.maas.scheduler.app.service.GpuUsageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

/**
 * GPU Governor 内部接口（集群内，经网关内部路由访问）。
 *
 * <p>分层：adapter/web。显存预算准入，与 model cache lease 区分。</p>
 */
@Tag(name = "GPU Governor 内部接口")
@RestController
@RequestMapping("/internal/gpu")
public class InternalGpuGovernorController {

    private final GpuLeaseService leaseService;
    private final GpuUsageService usageService;
    private final GpuTaskContextService taskContextService;
    private final GpuQosDemandService qosDemandService;

    public InternalGpuGovernorController(GpuLeaseService leaseService,
                                         GpuUsageService usageService,
                                         GpuTaskContextService taskContextService,
                                         GpuQosDemandService qosDemandService) {
        this.leaseService = leaseService;
        this.usageService = usageService;
        this.taskContextService = taskContextService;
        this.qosDemandService = qosDemandService;
    }

    /** 申请 GPU 租约。 */
    @Operation(summary = "申请 GPU 租约（内部）")
    @PostMapping("/leases")
    public Result<GpuLeaseResponse> acquire(@Valid @RequestBody GpuLeaseRequest request) {
        return Result.ok(leaseService.acquire(TenantContext.getTenantId(), request));
    }

    /** 无副作用准入预检。 */
    @Operation(summary = "GPU 准入预检（内部，不创建租约）")
    @PostMapping("/leases/preflight")
    public Result<com.maas.scheduler.adapter.web.dto.GpuPreflightResponse> preflight(
            @Valid @RequestBody com.maas.scheduler.adapter.web.dto.GpuPreflightRequest request) {
        return Result.ok(leaseService.preflight(TenantContext.getTenantId(),
                request.runtimeType(), request.requiredMb(), request.nodeId()));
    }

    /** 租约列表。 */
    @Operation(summary = "GPU 租约列表（内部）")
    @GetMapping("/leases")
    public Result<java.util.List<GpuLeaseResponse>> leases(
            @RequestParam(defaultValue = "") String state,
            @RequestParam(defaultValue = "200") int limit) {
        return Result.ok(leaseService.leases(TenantContext.getTenantId(), state, limit));
    }

    /** 按任务 ID 查询活跃租约；客户端超时后用于对账。 */
    @Operation(summary = "按任务查询活跃 GPU 租约（内部）")
    @GetMapping("/leases/by-task")
    public Result<GpuLeaseResponse> byTask(@RequestParam String taskId) {
        GpuLeaseResponse lease = leaseService.activeByTask(TenantContext.getTenantId(), taskId);
        if (lease == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 租约不存在");
        }
        return Result.ok(lease);
    }

    /** 查询租约。 */
    @Operation(summary = "查询 GPU 租约（内部）")
    @GetMapping("/leases/{id}")
    public Result<GpuLeaseResponse> get(@PathVariable long id) {
        GpuLeaseResponse lease = leaseService.get(TenantContext.getTenantId(), id);
        if (lease == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 租约不存在");
        }
        return Result.ok(lease);
    }

    /** 续租。 */
    @Operation(summary = "GPU 租约续租（内部）")
    @PostMapping("/leases/{id}/heartbeat")
    public Result<Void> heartbeat(@PathVariable long id,
                                  @RequestHeader("X-Gpu-Fencing-Token") String token,
                                  @RequestParam(defaultValue = "900") int ttlSeconds) {
        leaseService.heartbeat(id, token, ttlSeconds);
        return Result.ok();
    }

    /** 释放/取消租约；返回后可能仍为 RELEASING。 */
    @Operation(summary = "GPU 租约释放（内部）")
    @DeleteMapping("/leases/{id}")
    public Result<Void> release(@PathVariable long id,
                                @RequestHeader("X-Gpu-Fencing-Token") String token,
                                @RequestParam(defaultValue = "released") String reason,
                                @RequestParam(required = false) Long observedReleasedMb) {
        leaseService.release(id, token, reason, observedReleasedMb);
        return Result.ok();
    }

    /** 注册 QoS demand；交互任务用于让出，BATCH 仅用于可见性/准入。 */
    @Operation(summary = "注册 GPU QoS demand（内部）")
    @PostMapping("/qos/demands")
    public Result<Map<String, Object>> registerDemand(
            @RequestBody GpuQosDemandRequest request) {
        return Result.ok(qosDemandService.register(TenantContext.getTenantId(), request));
    }

    /** 续期 QoS demand。 */
    @Operation(summary = "续期 GPU QoS demand（内部）")
    @PostMapping("/qos/demands/{id}/heartbeat")
    public Result<Void> heartbeatDemand(@PathVariable long id,
                                        @RequestParam(defaultValue = "90") int ttlSeconds) {
        qosDemandService.heartbeat(TenantContext.getTenantId(), id, ttlSeconds);
        return Result.ok();
    }

    /** 释放 QoS demand。 */
    @Operation(summary = "释放 GPU QoS demand（内部）")
    @DeleteMapping("/qos/demands/{id}")
    public Result<Void> releaseDemand(@PathVariable long id) {
        qosDemandService.release(TenantContext.getTenantId(), id);
        return Result.ok();
    }

    /** 查询 QoS demand；按节点/设备/池/qosClass 过滤。 */
    @Operation(summary = "查询 GPU QoS demand（内部）")
    @GetMapping("/qos/demands")
    public Result<Map<String, Object>> demandState(
            @RequestParam(required = false) String nodeId,
            @RequestParam(required = false) Integer deviceIndex,
            @RequestParam(required = false) String pool,
            @RequestParam(defaultValue = "") String qosClass) {
        return Result.ok(qosDemandService.state(TenantContext.getTenantId(),
                nodeId, deviceIndex, pool, qosClass));
    }

    /** 兼容旧入口：注册交互 demand。 */
    @Operation(summary = "注册 GPU 交互 demand（内部，兼容）")
    @PostMapping("/qos/interactive")
    public Result<Map<String, Object>> registerInteractive(
            @RequestBody Map<String, Object> body) {
        String taskId = String.valueOf(body.getOrDefault("taskId", ""));
        String runtimeType = String.valueOf(body.getOrDefault("runtimeType", ""));
        String workerId = String.valueOf(body.getOrDefault("workerId", ""));
        int ttlSeconds = body.get("ttlSeconds") instanceof Number n ? n.intValue() : 90;
        GpuQosDemandRequest request = new GpuQosDemandRequest(
                taskId, runtimeType, "INTERACTIVE", workerId,
                null, null, null, 50, null, "user-request", ttlSeconds);
        return Result.ok(qosDemandService.register(TenantContext.getTenantId(), request));
    }

    /** 兼容旧入口：交互 demand 续期。 */
    @Operation(summary = "GPU 交互 demand 续期（内部，兼容）")
    @PostMapping("/qos/interactive/{id}/heartbeat")
    public Result<Void> heartbeatInteractive(@PathVariable long id,
                                              @RequestParam(defaultValue = "90") int ttlSeconds) {
        qosDemandService.heartbeat(TenantContext.getTenantId(), id, ttlSeconds);
        return Result.ok();
    }

    /** 兼容旧入口：释放交互 demand。 */
    @Operation(summary = "释放 GPU 交互 demand（内部，兼容）")
    @DeleteMapping("/qos/interactive/{id}")
    public Result<Void> releaseInteractive(@PathVariable long id) {
        qosDemandService.release(TenantContext.getTenantId(), id);
        return Result.ok();
    }

    /** 兼容旧入口：交互 demand 查询。 */
    @Operation(summary = "查询 GPU 交互 demand（内部，兼容）")
    @GetMapping("/qos/interactive")
    public Result<Map<String, Object>> interactiveState() {
        return Result.ok(qosDemandService.state(TenantContext.getTenantId()));
    }

    /** 运行时任务上下文上报。 */
    @Operation(summary = "GPU 任务上下文上报（内部）")
    @PostMapping("/task-context")
    public Result<Void> taskContext(@jakarta.validation.Valid @RequestBody GpuTaskContextRequest request) {
        taskContextService.upsert(TenantContext.getTenantId(), request);
        return Result.ok();
    }

    /** 状态。 */
    @Operation(summary = "GPU Governor 状态（内部）")
    @GetMapping("/status")
    public Result<GpuGovernorStatusResponse> status() {
        return Result.ok(leaseService.status(TenantContext.getTenantId()));
    }

    /** 租约/实际/未纳管总览。 */
    @Operation(summary = "GPU 租约与未纳管总览（内部）")
    @GetMapping("/usage")
    public Result<GpuResponses.UsageView> usage() {
        return Result.ok(usageService.usage());
    }

    /** 未纳管进程/容器列表。 */
    @Operation(summary = "GPU 未纳管列表（内部）")
    @GetMapping("/unmanaged")
    public Result<java.util.List<GpuResponses.UnmanagedView>> unmanaged() {
        return Result.ok(usageService.unmanaged());
    }
}
