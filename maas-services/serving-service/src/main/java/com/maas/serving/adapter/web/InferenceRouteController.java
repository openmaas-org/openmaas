/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.serving.adapter.web.dto.InferenceRouteCreateRequest;
import com.maas.serving.adapter.web.dto.InferenceRouteEventResponse;
import com.maas.serving.adapter.web.dto.InferenceRoutePolicyRequest;
import com.maas.serving.adapter.web.dto.InferenceRouteQualityResponse;
import com.maas.serving.adapter.web.dto.InferenceRouteResolveRequest;
import com.maas.serving.adapter.web.dto.InferenceRouteResolveResponse;
import com.maas.serving.adapter.web.dto.InferenceRouteResponse;
import com.maas.serving.adapter.web.dto.InferenceRouteWeightRequest;
import com.maas.serving.app.service.InferenceRouteQualityService;
import com.maas.serving.app.service.InferenceRouteService;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.repository.InferenceRouteQualitySampleRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 推理路由接口：stable/canary 权重与会话 sticky。
 *
 * <p>分层：adapter/web。1b 只做手动权重，不自动晋级。</p>
 */
@Tag(name = "推理路由", description = "stable/canary 灰度权重与会话 sticky")
@RestController
@RequestMapping("/api/v1/inference-routes")
public class InferenceRouteController {

    private final InferenceRouteService routeService;
    private final InferenceRouteQualityService qualityService;

    public InferenceRouteController(InferenceRouteService routeService,
                                    InferenceRouteQualityService qualityService) {
        this.routeService = routeService;
        this.qualityService = qualityService;
    }

    /** 创建路由。 */
    @Operation(summary = "创建推理路由")
    @RequirePermission(module = "inference", action = "create")
    @PostMapping
    public Result<InferenceRouteResponse> create(
            @Valid @RequestBody InferenceRouteCreateRequest request) {
        InferenceRoute route = routeService.create(request.name(), request.stableEndpointId(),
                request.canaryEndpointId(), request.canaryWeight(), request.stickyKey(),
                request.gatePolicyJson());
        return Result.ok(InferenceRouteResponse.from(route));
    }

    /** 路由列表。 */
    @Operation(summary = "推理路由列表")
    @RequirePermission(module = "inference", action = "read")
    @GetMapping
    public Result<List<InferenceRouteResponse>> list() {
        return Result.ok(routeService.list().stream().map(InferenceRouteResponse::from).toList());
    }

    /** 路由详情。 */
    @Operation(summary = "推理路由详情")
    @RequirePermission(module = "inference", action = "read")
    @GetMapping("/{id}")
    public Result<InferenceRouteResponse> get(@PathVariable Long id) {
        return Result.ok(InferenceRouteResponse.from(routeService.get(id)));
    }

    /** 更新门禁策略。 */
    @Operation(summary = "更新推理路由门禁策略")
    @RequirePermission(module = "inference", action = "update")
    @PutMapping("/{id}/policy")
    public Result<InferenceRouteResponse> updatePolicy(
            @PathVariable Long id,
            @Valid @RequestBody InferenceRoutePolicyRequest request) {
        return Result.ok(InferenceRouteResponse.from(
                routeService.updatePolicy(id, request.gatePolicyJson())));
    }

    /** 手动回滚。 */
    @Operation(summary = "手动回滚推理路由到 stable")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/{id}/rollback")
    public Result<InferenceRouteResponse> manualRollback(@PathVariable Long id) {
        return Result.ok(InferenceRouteResponse.from(
                routeService.manualRollback(id, "manual rollback")));
    }

    /** 调整权重。 */
    @Operation(summary = "调整推理路由灰度权重")
    @RequirePermission(module = "inference", action = "update")
    @PutMapping("/{id}/weight")
    public Result<InferenceRouteResponse> updateWeight(@PathVariable Long id,
                                                       @Valid @RequestBody InferenceRouteWeightRequest request) {
        return Result.ok(InferenceRouteResponse.from(routeService.updateWeight(id, request.weight())));
    }

    /** 路由事件。 */
    @Operation(summary = "推理路由事件列表")
    @RequirePermission(module = "inference", action = "read")
    @GetMapping("/{id}/events")
    public Result<List<InferenceRouteEventResponse>> events(@PathVariable Long id) {
        return Result.ok(routeService.events(id).stream()
                .map(InferenceRouteEventResponse::from).toList());
    }

    /** judge 抽样汇总。 */
    @Operation(summary = "推理路由 judge 抽样汇总")
    @RequirePermission(module = "inference", action = "read")
    @GetMapping("/{id}/quality")
    public Result<InferenceRouteQualityResponse> quality(
            @PathVariable Long id,
            @RequestParam(defaultValue = "15m") String window) {
        InferenceRouteQualitySampleRepository.Summary judge =
                qualityService.summary(id, window, "judge");
        InferenceRouteQualitySampleRepository.Summary rule =
                qualityService.summary(id, window, "rule");
        return Result.ok(new InferenceRouteQualityResponse(judge.samples(),
                judge.failures(), rate(judge), rule.samples(), rule.failures(), rate(rule)));
    }

    /** 会话级 sticky 解析。 */
    @Operation(summary = "解析路由命中的端点（会话 sticky）")
    @RequirePermission(module = "inference", action = "read")
    @PostMapping("/{id}/resolve")
    public Result<InferenceRouteResolveResponse> resolve(@PathVariable Long id,
                                                         @RequestBody(required = false) InferenceRouteResolveRequest request) {
        String sessionId = request == null ? null : request.sessionId();
        InferenceRouteService.ResolveResult result = routeService.resolve(id, sessionId);
        return Result.ok(new InferenceRouteResolveResponse(
                result.endpointId(), result.branch(), result.canaryWeight()));
    }

    private static double rate(InferenceRouteQualitySampleRepository.Summary summary) {
        return summary.samples() == 0 ? 0
                : summary.failures() * 100.0 / summary.samples();
    }
}
