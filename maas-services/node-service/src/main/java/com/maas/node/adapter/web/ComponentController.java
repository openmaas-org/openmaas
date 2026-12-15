/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.web.security.RequirePermission;
import com.maas.node.adapter.web.dto.ComponentLogResponse;
import com.maas.node.adapter.web.dto.ComponentUpgradeRequest;
import com.maas.node.adapter.web.dto.NodeComponentResponse;
import com.maas.node.adapter.web.dto.ComponentDetailResponse;
import com.maas.node.adapter.web.dto.ComponentBatchResult;
import com.maas.node.adapter.web.dto.ComponentConfigRequest;
import com.maas.node.adapter.web.dto.ComponentMetrics;
import com.maas.node.adapter.web.dto.ComponentRoleSummary;
import com.maas.node.adapter.web.dto.ImagePreview;
import com.maas.node.adapter.web.dto.ContainerInspect;
import com.maas.node.adapter.web.dto.ExecResult;
import com.maas.node.app.service.ComponentCatalogService;
import com.maas.node.app.service.NodeComponentService;
import com.maas.node.app.support.RegistryHostResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 组件管理接口（跨节点总览与生命周期操作）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "节点-组件")
@RestController
@RequestMapping("/api/v1/components")
@RequirePermission(module = "node", action = "read")
public class ComponentController {

    private final NodeComponentService componentService;
    private final NodeWebAssembler assembler;
    private final ComponentCatalogService catalogService;
    private final RegistryHostResolver registryHostResolver;

    public ComponentController(NodeComponentService componentService, NodeWebAssembler assembler,
                               ComponentCatalogService catalogService, RegistryHostResolver registryHostResolver) {
        this.componentService = componentService;
        this.assembler = assembler;
        this.catalogService = catalogService;
        this.registryHostResolver = registryHostResolver;
    }

    /** 组件总览（跨节点）。 */
    @Operation(summary = "组件总览")
    @GetMapping
    public Result<List<NodeComponentResponse>> list(
            @RequestParam(defaultValue = "false") boolean includeRemoved) {
        List<com.maas.node.domain.entity.NodeComponent> list = componentService.listAll().stream()
                .filter(c -> includeRemoved || !com.maas.node.domain.entity.NodeComponent.STATUS_REMOVED
                        .equals(c.getStatus()))
                .toList();
        return Result.ok(assembler.toComponentResponses(list));
    }

    /** 组件分页列表（异步列表用，服务端搜索/筛选）。 */
    @Operation(summary = "组件分页列表")
    @GetMapping("/page")
    public Result<PageResult<NodeComponentResponse>> page(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String nodeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String archived,
            @RequestParam(defaultValue = "false") boolean includeRemoved) {
        com.maas.common.core.result.PageResult<com.maas.node.domain.entity.NodeComponent> result =
                componentService.page(includeRemoved, keyword, role, nodeId, status, kind, archived,
                        page, size);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                assembler.toComponentResponses(result.records())));
    }

    /** 组件角色目录（全部角色，供筛选与展示；不查询 registry）。 */
    @Operation(summary = "组件角色目录")
    @GetMapping("/roles")
    public Result<List<ComponentCatalogService.RoleItem>> roles() {
        return Result.ok(catalogService.roles());
    }

    /** 组件角色全局聚合（服务/作业分开统计）。 */
    @Operation(summary = "组件角色聚合")
    @GetMapping("/role-summary")
    public Result<List<ComponentRoleSummary>> roleSummary(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String nodeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String archived,
            @RequestParam(defaultValue = "false") boolean includeRemoved) {
        Map<String, ComponentCatalogService.RoleItem> catalog = catalogService.roles().stream()
                .collect(java.util.stream.Collectors.toMap(ComponentCatalogService.RoleItem::role,
                        item -> item, (a, b) -> a));
        Map<String, Map<String, Long>> counts = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : componentService.roleStatusCounts(includeRemoved, keyword,
                role, nodeId, status, kind, archived)) {
            String key = NodeComponentService.canonicalRole(String.valueOf(row.get("role")));
            String state = String.valueOf(row.get("status"));
            long count = ((Number) row.getOrDefault("cnt", 0)).longValue();
            counts.computeIfAbsent(key, k -> new java.util.HashMap<>()).merge(state, count, Long::sum);
        }
        List<ComponentRoleSummary> out = new java.util.ArrayList<>();
        for (Map.Entry<String, Map<String, Long>> entry : counts.entrySet()) {
            String key = entry.getKey();
            ComponentCatalogService.RoleItem meta = catalog.get(key);
            Map<String, Long> value = entry.getValue();
            long total = value.values().stream().mapToLong(Long::longValue).sum();
            out.add(new ComponentRoleSummary(key,
                    meta == null ? key : meta.nameZh(), meta == null ? key : meta.nameEn(),
                    meta == null ? null : meta.description(), total,
                    value.getOrDefault("running", 0L), value.getOrDefault("stopped", 0L),
                    value.getOrDefault("failed", 0L), value.getOrDefault("unknown", 0L)));
        }
        out.sort(java.util.Comparator.comparing(ComponentRoleSummary::role));
        return Result.ok(out);
    }

    /** 组件实时指标。 */
    @Operation(summary = "组件实时指标")
    @GetMapping("/{componentId}/metrics")
    public Result<ComponentMetrics> metrics(@PathVariable String componentId) {
        return Result.ok(componentService.metrics(componentId));
    }

    /** 容器命令执行（一次性）。 */
    @Operation(summary = "容器命令执行")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{componentId}/exec")
    public Result<ExecResult> exec(@PathVariable String componentId, @RequestBody ExecRequest request,
                                   @org.springframework.web.bind.annotation.RequestHeader(
                                           value = "X-Username", required = false) String actor) {
        return Result.ok(componentService.exec(componentId, request.command(), request.timeoutSeconds(), actor));
    }

    /**
     * 命令执行请求。
     *
     * @param command        命令
     * @param timeoutSeconds 超时（秒，可空）
     */
    public record ExecRequest(String command, Integer timeoutSeconds) {
    }

    /** 组件镜像可用版本（用于升级/降级选择）。 */
    @Operation(summary = "组件镜像可用版本")
    @GetMapping("/{componentId}/image-versions")
    public Result<com.fasterxml.jackson.databind.JsonNode> imageVersions(@PathVariable String componentId) {
        return Result.ok(componentService.imageVersions(componentId));
    }

    /** 容器实例检视（按需）。 */
    @Operation(summary = "容器实例检视")
    @GetMapping("/{componentId}/inspect")
    public Result<ContainerInspect> inspect(@PathVariable String componentId) {
        return Result.ok(componentService.inspect(componentId));
    }

    /** 镜像预览（升级前 digest/平台）。 */
    @Operation(summary = "镜像预览")
    @GetMapping("/image-preview")
    public Result<ImagePreview> imagePreview(@RequestParam String image, @RequestParam(required = false) String tag) {
        return Result.ok(componentService.previewImage(image, tag));
    }

    /** 回滚到上一版本。 */
    @Operation(summary = "回滚组件镜像")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{componentId}/rollback")
    public Result<NodeComponentResponse> rollback(@PathVariable String componentId) {
        return Result.ok(assembler.toResponse(componentService.rollback(componentId)));
    }

    /** 清理失败组件预览（在线/离线分布）。 */
    @Operation(summary = "清理失败组件预览")
    @GetMapping("/cleanup/preview")
    public Result<Map<String, Object>> cleanupPreview() {
        return Result.ok(componentService.cleanupPreview());
    }

    /** 按组件 ID 回收失效容器（仅在线节点）。 */
    @Operation(summary = "按组件回收失效容器")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/prune")
    public Result<List<ComponentBatchResult>> prune(@RequestBody BatchRequest request) {
        return Result.ok(componentService.pruneComponents(request.componentIds()));
    }

    /** 批量删除组件记录（作业清理/僵尸清理；预置组件拒绝）。 */
    @Operation(summary = "批量删除组件记录")
    @RequirePermission(module = "node", action = "delete")
    @PostMapping("/batch-remove")
    public Result<List<ComponentBatchResult>> batchRemove(@RequestBody BatchRequest request) {
        return Result.ok(componentService.batchRemove(request.componentIds()));
    }

    /** 批量操作。 */
    @Operation(summary = "组件批量操作")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/batch")
    public Result<List<ComponentBatchResult>> batch(@RequestBody BatchRequest request) {
        return Result.ok(componentService.batch(request.action(), request.componentIds()));
    }

    /** 组件详情（含事件时间线）。 */
    @Operation(summary = "组件详情")
    @GetMapping("/{componentId}")
    public Result<ComponentDetailResponse> detail(@PathVariable String componentId) {
        var component = componentService.get(componentId);
        return Result.ok(new ComponentDetailResponse(assembler.toResponse(component),
                componentService.events(componentId)));
    }

    /** 组件事件时间线。 */
    @Operation(summary = "组件事件")
    @GetMapping("/{componentId}/events")
    public Result<java.util.List<com.maas.node.domain.vo.ComponentEvent>> events(@PathVariable String componentId) {
        return Result.ok(componentService.events(componentId));
    }

    /**
     * 批量操作请求。
     *
     * @param action       动作（start/stop/restart/upgrade/uninstall）
     * @param componentIds 组件 ID 列表
     */
    public record BatchRequest(String action, List<String> componentIds) {
    }

    /** 组件镜像目录（角色 + 本地仓全路径 + 可用版本）。 */
    @Operation(summary = "组件镜像目录")
    @GetMapping("/image-catalog")
    public Result<List<ComponentCatalogService.Item>> imageCatalog(
            @org.springframework.web.bind.annotation.RequestHeader(value = "X-Forwarded-Host", required = false) String fwdHost,
            jakarta.servlet.http.HttpServletRequest request) {
        String registry = registryHostResolver.resolve(request);
        return Result.ok(catalogService.catalog(registry));
    }

    /** 组件角色预设。 */
    @Operation(summary = "组件角色预设")
    @GetMapping("/presets")
    public Result<List<NodeComponentService.Preset>> presets() {
        return Result.ok(componentService.presets());
    }

    /** 清理失败组件。 */
    @Operation(summary = "清理失败组件")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/cleanup")
    public Result<Integer> cleanup() {
        return Result.ok(componentService.cleanupFailed());
    }

    /** 彻底删除组件（僵尸清理；预置组件拒绝）。 */
    @Operation(summary = "彻底删除组件")
    @RequirePermission(module = "node", action = "delete")
    @DeleteMapping("/{componentId}")
    public Result<Void> remove(@PathVariable String componentId) {
        componentService.remove(componentId);
        return Result.ok();
    }

    /** 启停/重启/卸载。 */
    @Operation(summary = "组件操作")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{componentId}/{action}")
    public Result<NodeComponentResponse> action(@PathVariable String componentId,
                                                @PathVariable String action) {
        return Result.ok(assembler.toResponse(componentService.action(componentId, action, null, null)));
    }

    /** 组件日志（tail/检索）。 */
    @Operation(summary = "组件日志")
    @GetMapping("/{componentId}/logs")
    public Result<ComponentLogResponse> logs(@PathVariable String componentId,
                                             @RequestParam(required = false) Integer tail,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String level,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size) {
        var result = componentService.logs(componentId, tail, keyword, level, page, size);
        return Result.ok(new ComponentLogResponse(result.lines(), result.total()));
    }

    /** 组件诊断：DB 元数据 + 节点侧容器实况（状态/退出码/OOM/挂载/特权 + 日志尾部）。 */
    @Operation(summary = "组件诊断")
    @GetMapping("/{componentId}/diagnose")
    public Result<java.util.Map<String, Object>> diagnose(@PathVariable String componentId,
                                                          @RequestParam(required = false) Integer tail) {
        return Result.ok(componentService.diagnose(componentId, tail));
    }

    /** 组件重试（自愈）：按已落库规格重建容器（不存在则重建、存在则替换）。 */
    @Operation(summary = "组件重试（自愈）")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{componentId}/retry")
    public Result<NodeComponentResponse> retry(@PathVariable String componentId) {
        return Result.ok(assembler.toResponse(componentService.retry(componentId)));
    }

    /** 在线编辑组件配置（环境变量/资源/日志级别，重建容器生效）。 */
    @Operation(summary = "在线编辑组件配置")
    @RequirePermission(module = "node", action = "update")
    @PutMapping("/{componentId}/config")
    public Result<NodeComponentResponse> updateConfig(
            @PathVariable String componentId,
            @RequestBody ComponentConfigRequest request,
            @org.springframework.web.bind.annotation.RequestHeader(
                    value = "X-Username", required = false) String actor) {
        WsPayloads.ComponentResources resources = request.resources() == null ? null
                : new WsPayloads.ComponentResources(request.resources().cpu(),
                        request.resources().memory(), request.resources().gpuCount(), null);
        return Result.ok(assembler.toResponse(componentService.updateConfig(
                componentId, request.env(), resources, request.logLevel(), actor)));
    }

    /** 升级（新镜像）。 */
    @Operation(summary = "升级组件")
    @RequirePermission(module = "node", action = "update")
    @PostMapping("/{componentId}/upgrade")
    public Result<NodeComponentResponse> upgrade(@PathVariable String componentId,
                                                 @Valid @RequestBody ComponentUpgradeRequest request) {
        return Result.ok(assembler.toResponse(componentService.action(componentId, "upgrade",
                request.image(), request.tag())));
    }
}
