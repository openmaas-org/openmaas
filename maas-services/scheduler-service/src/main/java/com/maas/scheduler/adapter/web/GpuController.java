/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.adapter.web.dto.GpuAllowanceRequest;
import com.maas.scheduler.adapter.web.dto.GpuLeaseAckRequest;
import com.maas.scheduler.adapter.web.dto.GpuLeaseBatchAckRequest;
import com.maas.scheduler.adapter.web.dto.GpuPolicyUpdateRequest;
import com.maas.scheduler.app.service.GpuPolicyService;
import com.maas.scheduler.app.service.GpuReleaseService;
import com.maas.scheduler.app.service.GpuQueryService;
import com.maas.scheduler.app.service.GpuObservabilityService;
import com.maas.scheduler.app.service.GpuUsageService;
import com.maas.scheduler.app.service.GpuLeaseService;
import com.maas.common.gpu.GpuLeaseResponse;
import com.maas.scheduler.adapter.web.dto.GpuLeaseView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * GPU 资源只读接口（M1-⑤）。
 *
 * <p>分层：adapter/web。查询集群物理卡、任务分配与调度事件。</p>
 */
@Tag(name = "GPU 资源", description = "GPU 可见性：集群视图 / 任务分配 / 调度事件（M1 只读）")
@RestController
@RequestMapping("/api/v1")
@RequirePermission(module = "gpu", action = "read")
public class GpuController {

    private final GpuQueryService queryService;
    private final GpuPolicyService policyService;
    private final GpuReleaseService releaseService;
    private final GpuUsageService usageService;
    private final GpuLeaseService leaseService;
    private final GpuObservabilityService observabilityService;

    public GpuController(GpuQueryService queryService, GpuPolicyService policyService,
                         GpuReleaseService releaseService, GpuUsageService usageService,
                         GpuLeaseService leaseService,
                         GpuObservabilityService observabilityService) {
        this.queryService = queryService;
        this.policyService = policyService;
        this.releaseService = releaseService;
        this.usageService = usageService;
        this.leaseService = leaseService;
        this.observabilityService = observabilityService;
    }

    /**
     * 集群物理视图（按节点分组）。
     *
     * @return 节点与卡列表
     */
    @Operation(summary = "集群 GPU 视图")
    @GetMapping("/gpus")
    public Result<List<GpuResponses.NodeView>> nodes() {
        return Result.ok(queryService.nodes());
    }

    /** 集群最新快照（5s 缓存）。 */
    @Operation(summary = "集群 GPU 最新快照")
    @GetMapping("/gpus/latest")
    public Result<List<GpuResponses.NodeView>> latest() {
        return Result.ok(queryService.latest());
    }

    /** 单卡时序指标。 */
    @Operation(summary = "单卡 GPU 时序指标")
    @GetMapping("/gpus/{nodeId}/{deviceIndex}/metrics")
    public Result<List<GpuResponses.MetricPoint>> metrics(
            @PathVariable String nodeId,
            @PathVariable int deviceIndex,
            @RequestParam(required = false) Long from,
            @RequestParam(required = false) Long to,
            @RequestParam(defaultValue = "15") int step) {
        return Result.ok(queryService.metrics(nodeId, deviceIndex, from, to, step));
    }

    /** GPU 卡片短窗指标摘要（批量，避免 N+1）。 */
    @Operation(summary = "GPU 卡片短窗指标摘要")
    @GetMapping("/gpus/metrics-summary")
    public Result<List<GpuResponses.MetricSummaryView>> metricSummaries(
            @RequestParam(defaultValue = "15") int minutes,
            @RequestParam(defaultValue = "16") int points) {
        return Result.ok(queryService.metricSummaries(minutes, points));
    }

    /**
     * 单卡详情。
     *
     * @param nodeId      节点
     * @param deviceIndex 卡序号
     * @return 卡详情
     */
    @Operation(summary = "单卡详情")
    @GetMapping("/gpus/{nodeId}/{deviceIndex}")
    public Result<GpuResponses.DeviceView> device(
            @Parameter(description = "节点 ID") @PathVariable String nodeId,
            @Parameter(description = "卡序号") @PathVariable int deviceIndex) {
        GpuResponses.DeviceView view = queryService.device(nodeId, deviceIndex);
        if (view == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 卡不存在");
        }
        return Result.ok(view);
    }

    /** GPU 租约/实际/未纳管总览。 */
    @Operation(summary = "GPU 租约与未纳管总览")
    @GetMapping("/gpu-usage")
    public Result<GpuResponses.UsageView> usage() {
        return Result.ok(usageService.usage());
    }

    /** 未纳管进程/容器列表。 */
    @Operation(summary = "GPU 未纳管进程列表")
    @GetMapping("/gpu-usage/unmanaged")
    public Result<List<GpuResponses.UnmanagedView>> unmanaged(
            @RequestParam(defaultValue = "") String q) {
        return Result.ok(usageService.unmanaged(q));
    }

    /** 设置设备级未纳管基线（仅管理员确认的 iGPU/系统保留）。 */
    @Operation(summary = "设置 GPU 设备未纳管基线")
    @RequirePermission(module = "gpu", action = "update")
    @org.springframework.web.bind.annotation.PutMapping(
            "/gpu-devices/{nodeId}/{deviceIndex}/unmanaged-allowance")
    public Result<Void> setUnmanagedAllowance(
            @PathVariable String nodeId,
            @PathVariable int deviceIndex,
            @Valid @RequestBody GpuAllowanceRequest request) {
        usageService.setAllowance(nodeId, deviceIndex, request.allowanceMb(), request.reason());
        return Result.ok();
    }

    /** 租约/队列列表；state=ACTIVE 返回队列、活跃、释放中、孤儿。 */
    @Operation(summary = "GPU 租约与队列列表")
    @GetMapping("/gpu-leases")
    public Result<List<GpuLeaseView>> leases(
            @RequestParam(defaultValue = "ACTIVE") String state,
            @RequestParam(defaultValue = "200") int limit) {
        return Result.ok(leaseService.leaseViews(TenantContext.getTenantId(), state, limit));
    }

    /** 服务端搜索租约。 */
    @Operation(summary = "GPU 租约搜索（服务端）")
    @GetMapping("/gpu-leases/page")
    public Result<PageResult<GpuLeaseView>> leasePage(
            @RequestParam(defaultValue = "ACTIVE") String state,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "") String q) {
        return Result.ok(leaseService.searchLeaseViews(TenantContext.getTenantId(), state, page, size, q));
    }

    /** 查询单个租约详情。 */
    @Operation(summary = "GPU 租约详情")
    @GetMapping("/gpu-leases/{id}")
    public Result<GpuLeaseView> lease(@PathVariable long id) {
        GpuLeaseView lease = leaseService.leaseView(TenantContext.getTenantId(), id);
        if (lease == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 租约不存在");
        }
        return Result.ok(lease);
    }

    /** 查询租约闭环时间线。 */
    @Operation(summary = "GPU 租约时间线")
    @GetMapping("/gpu-leases/{id}/timeline")
    public Result<List<GpuResponses.EventView>> leaseTimeline(@PathVariable long id) {
        return Result.ok(queryService.leaseTimeline(id));
    }

    /** 管理员取消排队中的租约（不终止 worker）。 */
    @Operation(summary = "取消排队 GPU 租约")
    @RequirePermission(module = "gpu", action = "update")
    @PostMapping("/gpu-leases/{id}/cancel")
    public Result<Void> cancelLease(@PathVariable long id,
                                    @RequestBody(required = false) GpuLeaseAckRequest request) {
        String reason = request == null || request.reason() == null
                || request.reason().isBlank() ? "cancelled by admin" : request.reason().trim();
        leaseService.cancelQueuedLease(TenantContext.getTenantId(), id, reason);
        return Result.ok();
    }

    /** 管理员确认清理孤儿租约（只标记 RELEASED，不自动 kill）。 */
    @Operation(summary = "确认清理孤儿 GPU 租约")
    @RequirePermission(module = "gpu", action = "update")
    @PostMapping("/gpu-leases/{id}/ack")
    public Result<GpuLeaseResponse> ackOrphan(
            @PathVariable long id,
            @Valid @RequestBody GpuLeaseAckRequest request) {
        return Result.ok(leaseService.ackOrphan(TenantContext.getTenantId(), id, request.reason()));
    }

    /** 批量确认清理孤儿租约。 */
    @Operation(summary = "批量确认清理孤儿 GPU 租约")
    @RequirePermission(module = "gpu", action = "update")
    @PostMapping("/gpu-leases/ack-orphans")
    public Result<Integer> ackOrphans(@Valid @RequestBody GpuLeaseBatchAckRequest request) {
        return Result.ok(leaseService.ackOrphans(TenantContext.getTenantId(), request.ids(),
                request.reason().trim()));
    }

    /**
     * 任务分配分页。
     *
     * @param runtimeType 运行时类型过滤
     * @param status      状态过滤
     * @param page        页码
     * @param size        每页
     * @return 分页结果
     */
    @Operation(summary = "GPU 任务分配列表")
    @GetMapping("/gpu-allocations")
    public Result<PageResult<GpuResponses.AllocationView>> allocations(
            @RequestParam(required = false) String runtimeType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.ok(queryService.allocations(runtimeType, status,
                page == null ? 1 : page, size == null ? 20 : size));
    }

    /**
     * 分配详情。
     *
     * @param id 分配 ID
     * @return 分配详情
     */
    @Operation(summary = "GPU 分配详情")
    @GetMapping("/gpu-allocations/{id}")
    public Result<GpuResponses.AllocationView> allocation(@PathVariable Long id) {
        GpuResponses.AllocationView view = queryService.allocation(id);
        if (view == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 分配记录不存在");
        }
        return Result.ok(view);
    }


    /** GPU 可观测性总览：租约、事件与缓存。 */
    @Operation(summary = "GPU 可观测性总览")
    @GetMapping("/gpu-observability")
    public Result<GpuResponses.ObservabilityView> observability(
            @RequestParam(defaultValue = "24") int windowHours) {
        return Result.ok(observabilityService.summary(TenantContext.getTenantId(), windowHours));
    }
    /**
     * 调度事件分页。
     *
     * @param type   事件类型过滤
     * @param nodeId 节点过滤
     * @param page   页码
     * @param size   每页
     * @return 分页结果
     */
    @Operation(summary = "GPU 调度事件列表")
    @GetMapping("/gpu-events")
    public Result<PageResult<GpuResponses.EventView>> events(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String nodeId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long from,
            @RequestParam(required = false) Long to,
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.ok(queryService.events(type, nodeId, q, from, to, archived,
                page == null ? 1 : page, size == null ? 20 : size));
    }

    /**
     * 调度事件聚合分页：同一操作 30 秒窗口内合并，原始事件保留在详情。
     */
    @Operation(summary = "GPU 调度事件聚合列表")
    @GetMapping("/gpu-events/groups")
    public Result<PageResult<GpuResponses.EventGroupView>> eventGroups(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String nodeId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long from,
            @RequestParam(required = false) Long to,
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(defaultValue = "false") boolean includeMetrics,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.ok(queryService.eventGroups(type, nodeId, q, from, to, archived,
                includeMetrics, page == null ? 1 : page, size == null ? 20 : size));
    }

    /**
     * 手动释放显存（M2）。
     *
     * @param id 分配 ID
     * @return 释放后的分配
     */
    @Operation(summary = "手动释放显存", description = "下发释放到运行时；幂等，失败重试后置 manual-unconfirmed")
    @RequirePermission(module = "gpu", action = "release")
    @org.springframework.web.bind.annotation.PostMapping("/gpu-allocations/{id}/release")
    public Result<GpuResponses.AllocationView> release(@PathVariable Long id) {
        return Result.ok(releaseService.release(id));
    }

    /**
     * 查询全部 GPU 策略。
     *
     * @return 策略列表
     */
    @Operation(summary = "GPU 策略列表")
    @RequirePermission(module = "quota", action = "read")
    @GetMapping("/gpu-policies")
    public Result<List<GpuResponses.PolicyView>> policies() {
        return Result.ok(policyService.list());
    }

    /**
     * 查询生效策略。
     *
     * @param scope    范围: global/runtime/endpoint
     * @param scopeKey 范围键（endpoint/runtime 时使用）
     * @return 生效策略
     */
    @Operation(summary = "查询生效 GPU 策略")
    @RequirePermission(module = "quota", action = "read")
    @GetMapping("/gpu-policies/{scope}")
    public Result<GpuResponses.PolicyView> policy(
            @Parameter(description = "范围") @PathVariable String scope,
            @RequestParam(required = false) String scopeKey,
            @RequestParam(required = false) String runtimeKey) {
        return Result.ok(policyService.effective(scope, scopeKey, runtimeKey));
    }

    /**
     * 更新 GPU 策略（M2：空闲卸载阈值/唤醒/训练释放）。
     *
     * @param scope   范围
     * @param request 更新请求
     * @return 更新后的策略
     */
    @Operation(summary = "更新 GPU 策略")
    @RequirePermission(module = "quota", action = "update")
    @PutMapping("/gpu-policies/{scope}")
    public Result<GpuResponses.PolicyView> updatePolicy(
            @Parameter(description = "范围") @PathVariable String scope,
            @Valid @RequestBody GpuPolicyUpdateRequest request) {
        return Result.ok(policyService.upsert(scope, request));
    }
}
