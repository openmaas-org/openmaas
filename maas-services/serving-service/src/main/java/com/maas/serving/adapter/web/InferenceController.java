/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.adapter.web.dto.InferenceCreateRequest;
import com.maas.serving.adapter.web.dto.InferenceQueryRequest;
import com.maas.serving.adapter.web.dto.InferenceResponse;
import com.maas.serving.app.dto.InferenceCreateCmd;
import com.maas.serving.app.dto.InferencePageQuery;
import com.maas.serving.app.service.InferenceCommandService;
import com.maas.serving.app.service.InferenceQueryService;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.adapter.web.InferencePublicEndpointResolver;
import com.maas.serving.domain.vo.Engine;
import com.maas.serving.domain.vo.InstanceStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 推理实例接口。
 *
 * <p>分层：adapter/web。创建时经 hub 下发 inference worker 部署。</p>
 */
@Tag(name = "推理服务", description = "推理实例的创建、查询、停止、删除")
@RestController
@RequestMapping("/api/v1/inference-instances")
@RequirePermission(module = "inference", action = "read")
public class InferenceController {

    private static final Logger log = LoggerFactory.getLogger(InferenceController.class);

    private final InferenceCommandService commandService;
    private final InferenceQueryService queryService;
    private final InferencePublicEndpointResolver publicEndpointResolver;

    public InferenceController(InferenceCommandService commandService,
                               InferenceQueryService queryService,
                               InferencePublicEndpointResolver publicEndpointResolver) {
        this.commandService = commandService;
        this.queryService = queryService;
        this.publicEndpointResolver = publicEndpointResolver;
    }

    /** 统一装配响应并补充当前请求可用的公共入口地址。 */
    private InferenceResponse response(InferenceInstance instance) {
        return response(instance, null);
    }

    /** 统一装配响应并补充当前请求可用的公共入口地址（可带一次性 Key）。 */
    private InferenceResponse response(InferenceInstance instance, String apiKeyOnce) {
        return InferenceWebAssembler.toResponse(instance, tenantId(), apiKeyOnce,
                publicEndpointResolver.resolve());
    }

    /**
     * 创建推理实例。
     *
     * @param request 创建请求
     * @return 新建实例（status=creating）
     */
    @Operation(summary = "创建推理实例", description = "校验制品后创建，有在线 inference worker 时立即下发部署")
    @RequirePermission(module = "inference", action = "create")
    @PostMapping
    public Result<InferenceResponse> create(@Valid @RequestBody InferenceCreateRequest request) {
        log.debug("[REST ENTRY] POST /api/v1/inference-instances name={} artifactId={} engine={}",
                request.name(), request.artifactId(), request.engine());
        InferenceCommandService.CreateResult result = commandService.create(new InferenceCreateCmd(
                request.name(), request.artifactId(), request.baseModelId(),
                parseEngine(request.engine()), request.precision(), request.device(),
                request.maxLoras(), request.maxLoraRank(), request.loraName(),
                request.deploymentType(), request.replicas(), request.gpuType(),
                request.gpuCount(), request.configJson()));
        log.debug("[REST EXIT] POST /api/v1/inference-instances status=200 instanceId={} status={}",
                result.instance().getId(), result.instance().getStatus());
        return Result.ok(response(result.instance(), result.apiKeyOnce()));
    }

    /**
     * 分页查询推理实例。
     *
     * @param request 查询条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询推理实例", description = "支持关键字、引擎、状态筛选")
    @GetMapping
    public Result<PageResult<InferenceResponse>> page(@Valid InferenceQueryRequest request) {
        InferencePageQuery query = new InferencePageQuery(
                pageOrDefault(request.page()), sizeOrDefault(request.size()), request.keyword(),
                parseEngineOrNull(request.engine()), parseStatusOrNull(request.status()));
        PageResult<InferenceInstance> page = queryService.page(query);
        List<InferenceResponse> records = page.records().stream()
                .map(instance -> response(instance))
                .toList();
        return Result.ok(PageResult.of(page.page(), page.size(), page.total(), records));
    }

    /**
     * 查询实例详情。
     *
     * @param id 实例 ID
     * @return 实例详情
     */
    @Operation(summary = "查询推理实例详情", description = "含 endpointUrl 与状态")
    @GetMapping("/{id}")
    public Result<InferenceResponse> detail(@Parameter(description = "实例 ID") @PathVariable Long id) {
        return Result.ok(response(queryService.detail(id)));
    }

    /**
     * 停止实例。
     *
     * @param id 实例 ID
     * @return 更新后的实例
     */
    @Operation(summary = "停止推理实例", description = "下发停止指令，实例置 stopped")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/{id}/stop")
    public Result<InferenceResponse> stop(@Parameter(description = "实例 ID") @PathVariable Long id) {
        return Result.ok(response(commandService.stop(id)));
    }

    /**
     * 删除实例（仅 stopped/failed）。
     *
     * @param id 实例 ID
     * @return 空结果
     */
    @Operation(summary = "删除推理实例", description = "仅 stopped/failed 可删")
    @RequirePermission(module = "inference", action = "delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@Parameter(description = "实例 ID") @PathVariable Long id) {
        commandService.delete(id);
        return Result.ok();
    }

    private long tenantId() {
        return TenantContext.getTenantId();
    }

    private long pageOrDefault(Integer page) {
        return page == null ? 1L : page;
    }

    private long sizeOrDefault(Integer size) {
        return size == null ? 20L : size;
    }

    /** 解析引擎；为空默认 vllm。 */
    private Engine parseEngine(String value) {
        if (value == null || value.isBlank()) {
            return Engine.VLLM;
        }
        try {
            return Engine.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法引擎: " + value);
        }
    }

    private Engine parseEngineOrNull(String value) {
        return (value == null || value.isBlank()) ? null : parseEngine(value);
    }

    private InstanceStatus parseStatusOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return InstanceStatus.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + value);
        }
    }
}
