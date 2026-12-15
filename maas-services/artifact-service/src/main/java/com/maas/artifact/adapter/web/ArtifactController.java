/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web;

import com.maas.artifact.adapter.web.dto.ArtifactAuditResponse;
import com.maas.artifact.adapter.web.dto.ArtifactGovernanceResponse;
import com.maas.artifact.adapter.web.dto.ArtifactPromoteRequest;
import com.maas.artifact.adapter.web.dto.ArtifactQueryRequest;
import com.maas.artifact.adapter.web.dto.ArtifactRegisterRequest;
import com.maas.artifact.adapter.web.dto.ArtifactResponse;
import com.maas.artifact.adapter.web.dto.EvalSummaryRequest;
import com.maas.artifact.adapter.web.dto.ModelCardDraftResponse;
import com.maas.artifact.adapter.web.dto.ModelCardRequest;
import com.maas.artifact.adapter.web.dto.ModelCardResponse;
import com.maas.artifact.app.support.ModelCardSupport;
import com.maas.artifact.app.dto.ArtifactPageQuery;
import com.maas.artifact.app.dto.ArtifactRegisterCmd;
import com.maas.artifact.app.service.ArtifactCommandService;
import com.maas.artifact.app.service.ArtifactQueryService;
import com.maas.artifact.app.service.ModelCardDraftService;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.vo.ArtifactStage;
import com.maas.artifact.domain.vo.ArtifactStatus;
import com.maas.artifact.domain.vo.ArtifactType;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 制品管理接口。
 *
 * <p>分层：adapter/web。制品由训练/压缩流程注册，供后续推理与晋级使用。</p>
 */
@Tag(name = "制品管理", description = "制品的注册、查询与阶段晋级")
@RestController
@RequestMapping("/api/v1/artifacts")
public class ArtifactController {

    private final ArtifactCommandService commandService;
    private final ArtifactQueryService queryService;
    private final ModelCardDraftService modelCardDraftService;

    public ArtifactController(ArtifactCommandService commandService,
                              ArtifactQueryService queryService,
                              ModelCardDraftService modelCardDraftService) {
        this.commandService = commandService;
        this.queryService = queryService;
        this.modelCardDraftService = modelCardDraftService;
    }

    /**
     * 注册制品。
     *
     * @param request 注册请求
     * @return 新建制品（status=registered，stage=DEV）
     */
    @Operation(summary = "注册制品", description = "训练/压缩产物落库，初始阶段 DEV")
    @PostMapping
    public Result<ArtifactResponse> register(@Valid @RequestBody ArtifactRegisterRequest request) {
        ModelArtifact artifact = commandService.register(new ArtifactRegisterCmd(
                request.name(), parseType(request.artifactType()), request.sourceType(),
                request.sourceJobId(), request.baseModelId(), request.parentArtifactId(),
                request.storageUri(), request.format(), request.sizeBytes(), request.checksum(),
                request.sourceHash(), request.metricsJson(), request.mode(), request.precision(),
                request.filesJson(), request.description()));
        return Result.ok(ArtifactWebAssembler.toResponse(artifact, tenantId()));
    }

    /**
     * 分页查询制品。
     *
     * @param request 查询条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询制品", description = "支持关键字、类型、阶段、状态筛选")
    @GetMapping
    public Result<PageResult<ArtifactResponse>> page(@Valid ArtifactQueryRequest request) {
        ArtifactPageQuery query = new ArtifactPageQuery(
                pageOrDefault(request.page()), sizeOrDefault(request.size()), request.keyword(),
                parseTypeOrNull(request.artifactType()), parseStageOrNull(request.stage()),
                parseStatusOrNull(request.status()), request.baseModelId(), request.sourceJobId(),
                request.missing());
        PageResult<ModelArtifact> page = queryService.page(query);
        List<ArtifactResponse> records = page.records().stream()
                .map(artifact -> ArtifactWebAssembler.toResponse(artifact, tenantId()))
                .toList();
        return Result.ok(PageResult.of(page.page(), page.size(), page.total(), records));
    }

    /**
     * 查询制品详情。
     *
     * @param id 制品 ID
     * @return 制品详情
     */
    @Operation(summary = "查询制品详情", description = "按 ID 查询")
    @GetMapping("/{id}")
    public Result<ArtifactResponse> detail(@Parameter(description = "制品 ID") @PathVariable Long id) {
        return Result.ok(ArtifactWebAssembler.toResponse(queryService.detail(id), tenantId()));
    }

    /** 制品治理摘要：缺评测/缺卡片/门禁。 */
    @Operation(summary = "查询制品治理摘要")
    @GetMapping("/{id}/governance")
    public Result<ArtifactGovernanceResponse> governance(@PathVariable Long id) {
        ModelArtifact artifact = queryService.detail(id);
        boolean evalPresent = artifact.getEvalSummaryJson() != null
                && !artifact.getEvalSummaryJson().isBlank();
        boolean cardComplete = ModelCardSupport.modelCardBlockers(
                artifact.getModelCardJson()).isEmpty();
        List<String> blockers = ModelCardSupport.releaseBlockers(
                artifact.getEvalSummaryJson(), artifact.getModelCardJson());
        return Result.ok(new ArtifactGovernanceResponse(evalPresent, cardComplete,
                blockers.isEmpty(), blockers));
    }

    /** 查询制品审计轨迹。 */
    @Operation(summary = "查询制品审计轨迹")
    @GetMapping("/{id}/audit")
    public Result<List<ArtifactAuditResponse>> audit(
            @PathVariable Long id,
            @Parameter(description = "返回条数，默认 50") @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int limit) {
        List<ArtifactAuditResponse> records = queryService.audits(id, limit).stream()
                .map(a -> new ArtifactAuditResponse(a.getId(), a.getAction(), a.getFromStage(),
                        a.getToStage(), a.getFromStatus(), a.getToStatus(), a.getActor(),
                        a.getDetailJson(), a.getCreatedAt()))
                .toList();
        return Result.ok(records);
    }

    /**
     * 晋级制品阶段（只前进）。
     *
     * @param id      制品 ID
     * @param request 晋级请求
     * @return 更新后的制品
     */
    @Operation(summary = "晋级制品阶段", description = "DEV→STAGING→PROD；到 PROD 置 available")
    @PostMapping("/{id}/promote")
    public Result<ArtifactResponse> promote(
            @Parameter(description = "制品 ID") @PathVariable Long id,
            @Valid @RequestBody ArtifactPromoteRequest request) {
        ModelArtifact artifact = commandService.promote(id, parseStage(request.stage()));
        return Result.ok(ArtifactWebAssembler.toResponse(artifact, tenantId()));
    }

    /**
     * 查询 Model Card。
     *
     * @param id 制品 ID
     * @return Model Card + 完整度
     */
    @Operation(summary = "查询 Model Card")
    @GetMapping("/{id}/model-card")
    public Result<ModelCardResponse> modelCard(
            @Parameter(description = "制品 ID") @PathVariable Long id) {
        ModelArtifact artifact = queryService.detail(id);
        List<String> blockers = ModelCardSupport.modelCardBlockers(artifact.getModelCardJson());
        return Result.ok(new ModelCardResponse(artifact.getModelCardJson(),
                blockers.isEmpty(), blockers));
    }

    /** 生成确定性 Model Card 草稿（不落库）。 */
    @Operation(summary = "生成 Model Card 草稿")
    @PostMapping("/{id}/model-card/draft")
    public Result<ModelCardDraftResponse> draftModelCard(@PathVariable Long id) {
        return Result.ok(modelCardDraftService.draft(id));
    }

    /**
     * 保存 Model Card（PROD 只读）。
     *
     * @param id      制品 ID
     * @param request 保存请求
     * @return 更新后的 Model Card
     */
    @Operation(summary = "保存 Model Card", description = "PROD 仅只读；保存前校验 schema v1 必填字段")
    @PutMapping("/{id}/model-card")
    public Result<ModelCardResponse> updateModelCard(
            @Parameter(description = "制品 ID") @PathVariable Long id,
            @Valid @RequestBody ModelCardRequest request) {
        ModelArtifact artifact = commandService.updateModelCard(id, request.modelCardJson());
        List<String> blockers = ModelCardSupport.modelCardBlockers(artifact.getModelCardJson());
        return Result.ok(new ModelCardResponse(artifact.getModelCardJson(),
                blockers.isEmpty(), blockers));
    }

    /**
     * 回写评测摘要（由 eval-service 调用）。
     *
     * @param id      制品 ID
     * @param request 摘要请求
     * @return 更新后的制品
     */
    @Operation(summary = "回写评测摘要", description = "更新 model_artifact.eval_summary_json，供晋级门禁消费")
    @PostMapping("/{id}/eval-summary")
    public Result<ArtifactResponse> updateEvalSummary(
            @Parameter(description = "制品 ID") @PathVariable Long id,
            @Valid @RequestBody EvalSummaryRequest request) {
        ModelArtifact artifact = commandService.updateEvalSummary(id, request.evalSummaryJson());
        return Result.ok(ArtifactWebAssembler.toResponse(artifact, tenantId()));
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

    /** 解析制品类型；非法 40000。 */
    private ArtifactType parseType(String value) {
        try {
            return ArtifactType.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法制品类型: " + value);
        }
    }

    private ArtifactType parseTypeOrNull(String value) {
        return (value == null || value.isBlank()) ? null : parseType(value);
    }

    /** 解析阶段；非法 40000。 */
    private ArtifactStage parseStage(String value) {
        try {
            return ArtifactStage.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法阶段: " + value);
        }
    }

    private ArtifactStage parseStageOrNull(String value) {
        return (value == null || value.isBlank()) ? null : parseStage(value);
    }

    /** 解析状态；非法 40000。 */
    private ArtifactStatus parseStatusOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ArtifactStatus.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + value);
        }
    }
}
