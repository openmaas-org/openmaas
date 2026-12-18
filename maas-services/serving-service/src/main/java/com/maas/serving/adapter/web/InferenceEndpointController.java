/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.adapter.web.dto.InferenceCapabilityResponse;
import com.maas.serving.adapter.web.dto.InferenceChatRequest;
import com.maas.serving.adapter.web.dto.InferenceCreateRequest;
import com.maas.serving.adapter.web.dto.InferenceQueryRequest;
import com.maas.serving.adapter.web.dto.InferenceResponse;
import com.maas.serving.adapter.web.dto.InferenceStatsResponse;
import com.maas.serving.adapter.web.dto.InferenceStatsSeriesResponse;
import com.maas.serving.adapter.web.dto.InferenceUpdateRequest;
import com.maas.serving.adapter.web.dto.InferenceVersionResponse;
import com.maas.serving.adapter.web.dto.LoadLoraRequest;
import com.maas.serving.adapter.web.dto.RollbackRequest;
import com.maas.serving.app.dto.InferenceCreateCmd;
import com.maas.serving.app.support.InferenceCapabilityCatalog;
import com.maas.serving.app.dto.InferenceUpdateCmd;
import com.maas.serving.app.dto.InferencePageQuery;
import com.maas.serving.app.service.InferenceChatService;
import com.maas.serving.app.service.InferenceCommandService;
import com.maas.serving.app.service.InferenceLogService;
import com.maas.serving.app.service.InferenceQueryService;
import com.maas.serving.app.service.InferenceStatsService;
import com.maas.serving.app.service.InferenceVersionService;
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
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 推理端点接口（基模 + 可选 LoRA 生命周期与对话转发）。
 *
 * <p>分层：adapter/web。复用 inference_instance 聚合，面向「端点」语义暴露。</p>
 */
@Tag(name = "推理端点", description = "推理端点的创建、启停、LoRA 加载与对话")
@RestController
@RequestMapping("/api/v1")
public class InferenceEndpointController {

    private static final Logger log = LoggerFactory.getLogger(InferenceEndpointController.class);

    private final InferenceCommandService commandService;
    private final InferenceQueryService queryService;
    private final InferenceLogService logService;
    private final InferenceChatService chatService;
    private final InferenceVersionService versionService;
    private final InferenceStatsService statsService;
    private final InferencePublicEndpointResolver publicEndpointResolver;

    public InferenceEndpointController(InferenceCommandService commandService,
                                       InferenceQueryService queryService,
                                       InferenceLogService logService,
                                       InferenceChatService chatService,
                                       InferenceVersionService versionService,
                                       InferenceStatsService statsService,
                                       InferencePublicEndpointResolver publicEndpointResolver) {
        this.commandService = commandService;
        this.queryService = queryService;
        this.logService = logService;
        this.chatService = chatService;
        this.versionService = versionService;
        this.statsService = statsService;
        this.publicEndpointResolver = publicEndpointResolver;
    }

    /**
     * 查询推理端点可创建能力。
     *
     * @return 引擎能力与创建约束
     */
    @Operation(summary = "查询推理端点能力", description = "前端创建表单与过滤器的单一事实源")
    @GetMapping("/inference-capabilities")
    public Result<InferenceCapabilityResponse> capabilities() {
        InferenceCapabilityCatalog.Capabilities caps = InferenceCapabilityCatalog.capabilities();
        List<InferenceCapabilityResponse.EngineCapability> engines = caps.engines().stream()
                .map(item -> new InferenceCapabilityResponse.EngineCapability(
                        item.engine(), item.enabled(), item.artifactTypes(), item.formats(),
                        item.streaming(), item.disabledReason()))
                .toList();
        InferenceCapabilityResponse.Constraints constraints =
                new InferenceCapabilityResponse.Constraints(
                        caps.constraints().replicas(), caps.constraints().deploymentTypes());
        return Result.ok(new InferenceCapabilityResponse(engines, constraints));
    }

    /**
     * 创建推理端点。
     *
     * @param request 创建请求
     * @return 新建端点
     */
    @Operation(summary = "创建推理端点", description = "校验 LoRA 制品与基模匹配后创建；同名运行中/停止复用，失败拒绝")
    @RequirePermission(module = "inference", action = "create")
    @PostMapping("/inference-endpoints")
    public Result<InferenceResponse> create(@Valid @RequestBody InferenceCreateRequest request) {
        InferenceCommandService.CreateResult result = commandService.create(new InferenceCreateCmd(
                request.name(), request.artifactId(), request.baseModelId(),
                parseEngine(request.engine()), request.precision(), request.device(),
                request.maxLoras(), request.maxLoraRank(), request.loraName(),
                request.deploymentType(), request.replicas(), request.gpuType(),
                request.gpuCount(), request.configJson()));
        return Result.ok(response(result.instance(), result.apiKeyOnce()));
    }

    /**
     * 分页查询推理端点。
     *
     * @param request 查询条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询推理端点")
    @GetMapping("/inference-endpoints")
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
     * 查询端点详情。
     *
     * @param id 端点 ID
     * @return 端点详情
     */
    @Operation(summary = "按名称查询推理端点")
    @GetMapping("/inference-endpoints/by-name")
    public Result<InferenceResponse> byName(@RequestParam String name) {
        return Result.ok(queryService.findByName(name)
                .map(i -> response(i)).orElse(null));
    }

    @Operation(summary = "查询推理端点详情")
    @GetMapping("/inference-endpoints/{id}")
    public Result<InferenceResponse> detail(@PathVariable Long id) {
        return Result.ok(response(queryService.detail(id)));
    }

    /**
     * 更新推理端点（PATCH，仅提交可编辑字段）。
     *
     * @param id      端点 ID
     * @param request 更新请求
     * @return 更新后的端点
     */
    @Operation(summary = "更新推理端点", description = "基模/LoRA 制品不可改；后端/精度/设备/LoRA/显存等需先停止")
    @RequirePermission(module = "inference", action = "update")
    @PatchMapping("/inference-endpoints/{id}")
    public Result<InferenceResponse> update(@PathVariable Long id,
                                            @Valid @RequestBody InferenceUpdateRequest request) {
        InferenceInstance instance = commandService.update(id, new InferenceUpdateCmd(
                request.name(), request.baseModelId(), request.artifactId(),
                request.engine(), request.precision(), request.device(),
                request.maxLoras(), request.maxLoraRank(), request.deploymentType(),
                request.replicas(), request.gpuCount(), request.configJson()));
        return Result.ok(response(instance));
    }

    /**
     * 启动端点。
     *
     * @param id 端点 ID
     * @return 更新后的端点
     */
    @Operation(summary = "启动推理端点")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/start")
    public Result<InferenceResponse> start(@PathVariable Long id) {
        return Result.ok(response(commandService.start(id)));
    }

    /**
     * 唤醒 cold 端点（异步：立即 202，状态另查）。
     *
     * @param id 端点 ID
     * @return 端点（creating）
     */
    @Operation(summary = "唤醒推理端点", description = "cold → creating 并下发；202 + 轮询状态")
    @RequirePermission(module = "inference", action = "wake")
    @PostMapping("/inference-endpoints/{id}/wake")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<InferenceResponse> wake(@PathVariable Long id) {
        return Result.ok(response(commandService.wake(id)));
    }

    /**
     * 释放显存/停止端点（保留记录）。
     *
     * @param id 端点 ID
     * @return 更新后的端点
     */
    @Operation(summary = "释放端点显存", description = "下发停止指令并归还显存，记录保留")
    @RequirePermission(module = "inference", action = "release")
    @PostMapping("/inference-endpoints/{id}/release")
    public Result<InferenceResponse> release(@PathVariable Long id) {
        return Result.ok(response(commandService.release(id)));
    }

    /**
     * 停止端点。
     *
     * @param id 端点 ID
     * @return 更新后的端点
     */
    @Operation(summary = "停止推理端点")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/stop")
    public Result<InferenceResponse> stop(@PathVariable Long id) {
        return Result.ok(response(commandService.stop(id)));
    }

    /**
     * 版本回滚：仅 stopped/failed；切换 artifact 后保持 stopped。
     *
     * @param id      端点 ID
     * @param request 目标 artifact
     * @return 更新后的端点
     */
    @Operation(summary = "回滚端点版本", description = "仅 stopped/failed；切换 artifact 后需 start")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/rollback")
    public Result<InferenceResponse> rollback(@PathVariable Long id,
                                              @Valid @RequestBody RollbackRequest request) {
        return Result.ok(response(
                commandService.rollback(id, request.artifactId())));
    }

    /**
     * 查询端点状态。
     *
     * @param id 端点 ID
     * @return 端点状态（复用详情结构）
     */
    @Operation(summary = "查询推理端点状态")
    @GetMapping("/inference-endpoints/{id}/status")
    public Result<InferenceResponse> status(@PathVariable Long id) {
        return Result.ok(response(queryService.detail(id)));
    }

    /**
     * 查询端点请求统计。
     *
     * @param id     端点 ID
     * @param window 1h/6h/24h/all
     * @return 统计快照
     */
    @Operation(summary = "查询端点请求统计", description = "内存最近窗口；重启后重置")
    @GetMapping("/inference-endpoints/{id}/stats")
    public Result<InferenceStatsResponse> stats(@PathVariable Long id,
                                                @RequestParam(defaultValue = "1h") String window) {
        queryService.detail(id);
        return Result.ok(InferenceStatsResponse.from(statsService.snapshot(id, window)));
    }

    /**
     * 查询端点请求统计趋势。
     *
     * @param id     端点 ID
     * @param window 1h/6h/24h/all
     * @return 分桶趋势
     */
    @Operation(summary = "查询端点请求统计趋势", description = "按窗口自动分桶，空桶补零")
    @GetMapping("/inference-endpoints/{id}/stats/series")
    public Result<InferenceStatsSeriesResponse> statsSeries(@PathVariable Long id,
                                                            @RequestParam(defaultValue = "1h") String window) {
        queryService.detail(id);
        return Result.ok(InferenceStatsSeriesResponse.from(statsService.series(id, window)));
    }

    /**
     * 查询端点版本历史。
     *
     * @param id 端点 ID
     * @return 版本列表（时间倒序）
     */
    @Operation(summary = "查询端点版本历史")
    @GetMapping("/inference-endpoints/{id}/versions")
    public Result<List<InferenceVersionResponse>> versions(@PathVariable Long id) {
        queryService.detail(id);
        return Result.ok(versionService.list(id).stream()
                .map(InferenceVersionResponse::from)
                .toList());
    }

    /**
     * 查询端点日志。
     *
     * @param id      端点 ID
     * @param limit   条数上限
     * @param level   级别过滤
     * @param keyword 关键字过滤
     * @return 日志行
     */
    @Operation(summary = "查询推理端点日志", description = "DB 回放最近日志；实时增量走 inference-log SSE")
    @GetMapping("/inference-endpoints/{id}/logs")
    public Result<List<InferenceLogService.LogLineResponse>> logs(
            @PathVariable Long id,
            @RequestParam(defaultValue = "2000") int limit,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String keyword) {
        return Result.ok(logService.list(id, limit, level, keyword));
    }

    /**
     * 加载/切换 LoRA。
     *
     * @param id      端点 ID
     * @param request LoRA 制品
     * @return 更新后的端点
     */
    @Operation(summary = "加载 LoRA", description = "adapter 来自平台制品，重启加载")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/load-lora")
    public Result<InferenceResponse> loadLora(@PathVariable Long id,
                                              @Valid @RequestBody LoadLoraRequest request) {
        return Result.ok(response(
                commandService.loadLora(id, request.artifactId(), request.loraName())));
    }

    /**
     * 卸载 LoRA。
     *
     * @param id 端点 ID
     * @return 更新后的端点
     */
    @Operation(summary = "卸载 LoRA", description = "回退基模并重启加载")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/unload-lora")
    public Result<InferenceResponse> unloadLora(@PathVariable Long id) {
        return Result.ok(response(commandService.unloadLora(id)));
    }

    /**
     * 开启临时免密调试。
     *
     * @param id      端点 ID
     * @param minutes 有效分钟数
     * @return 更新后的端点
     */
    @Operation(summary = "开启临时免密", description = "仅调试使用；到期自动恢复 API Key 鉴权")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/auth/disable")
    public Result<InferenceResponse> disableAuth(@PathVariable Long id,
                                                 @RequestParam(defaultValue = "30") int minutes) {
        return Result.ok(response(
                commandService.disableAuth(id, minutes)));
    }

    /**
     * 恢复 API Key 鉴权。
     *
     * @param id 端点 ID
     * @return 更新后的端点
     */
    @Operation(summary = "恢复 API Key 鉴权")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/auth/enable")
    public Result<InferenceResponse> enableAuth(@PathVariable Long id) {
        return Result.ok(response(
                commandService.enableAuth(id)));
    }

    /**
     * 轮换端点 API Key（旧 Key 立即失效）。
     *
     * @param id 端点 ID
     * @return 端点信息（apiKeyOnce 为本次新 Key）
     */
    @Operation(summary = "轮换端点 API Key", description = "明文仅本次返回；旧 Key 立即失效")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/api-key/rotate")
    public Result<InferenceResponse> rotateApiKey(@PathVariable Long id) {
        String key = commandService.rotateApiKey(id);
        return Result.ok(response(queryService.detail(id), key));
    }

    /**
     * 撤销端点 API Key。
     *
     * @param id 端点 ID
     * @return 更新后的端点
     */
    @Operation(summary = "撤销端点 API Key")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/inference-endpoints/{id}/api-key/revoke")
    public Result<InferenceResponse> revokeApiKey(@PathVariable Long id) {
        return Result.ok(response(
                commandService.revokeApiKey(id)));
    }

    /**
     * 对话（转发到运行时 OpenAI 兼容接口）。
     *
     * @param request 对话请求
     * @return 运行时响应 JSON
     */
    @Operation(summary = "推理对话", description = "转发到端点运行时 /v1/chat/completions")
    @PostMapping("/inference/chat")
    public Object chat(
            @RequestHeader(value = "X-API-Key", required = false) String apiKey,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody InferenceChatRequest request) {
        String key = apiKey;
        if ((key == null || key.isBlank()) && authorization != null
                && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            key = authorization.substring(7).trim();
        }
        log.debug("[REST ENTRY] POST /api/v1/inference/chat endpointId={} model={} stream={}",
                request.endpointId(), request.model(), request.stream());
        if (Boolean.TRUE.equals(request.stream())) {
            return chatService.stream(request, key);
        }
        return Result.ok(chatService.chat(request, key));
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

    private long tenantId() {
        return TenantContext.getTenantId();
    }

    private long pageOrDefault(Integer page) {
        return page == null ? 1L : page;
    }

    private long sizeOrDefault(Integer size) {
        return size == null ? 20L : size;
    }

    private Engine parseEngine(String value) {
        if (value == null || value.isBlank()) {
            return Engine.VLLM;
        }
        try {
            return Engine.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法后端: " + value);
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
