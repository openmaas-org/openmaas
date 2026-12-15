/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web;

import com.maas.basemodel.adapter.web.dto.BaseModelCreateRequest;
import com.maas.basemodel.adapter.web.dto.BaseModelQueryRequest;
import com.maas.basemodel.adapter.web.dto.BaseModelMetaResponse;
import com.maas.basemodel.adapter.web.dto.BaseModelResponse;
import com.maas.basemodel.adapter.web.dto.BaseModelUpdateRequest;
import com.maas.basemodel.app.dto.BaseModelCreateCmd;
import com.maas.basemodel.app.dto.BaseModelPageQuery;
import com.maas.basemodel.app.dto.BaseModelUpdateCmd;
import com.maas.basemodel.app.dto.BaseModelWithLatest;
import com.maas.basemodel.app.service.BaseModelCommandService;
import com.maas.basemodel.app.service.BaseModelQueryService;
import com.maas.basemodel.infrastructure.rpc.SourceMetaClient;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.vo.ModelStatus;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 基模管理接口。
 *
 * <p>分层：adapter/web。仅做参数校验与协议转换，业务编排在 app 层；租户由 X-Tenant-Id 解析。</p>
 */
@Tag(name = "基模管理", description = "基模的注册、查询、更新、软删")
@RestController
@RequestMapping("/api/v1/base-models")
public class BaseModelController {

    private static final Logger log = LoggerFactory.getLogger(BaseModelController.class);

    private final BaseModelCommandService commandService;
    private final BaseModelQueryService queryService;
    private final SourceMetaClient sourceMetaClient;
    private final com.maas.basemodel.app.service.BaseModelClassificationService classificationService;
    private final com.maas.basemodel.app.service.VariantSizeBackfillService variantSizeBackfillService;

    public BaseModelController(BaseModelCommandService commandService,
                               BaseModelQueryService queryService,
                               SourceMetaClient sourceMetaClient,
                               com.maas.basemodel.app.service.BaseModelClassificationService classificationService,
                               com.maas.basemodel.app.service.VariantSizeBackfillService variantSizeBackfillService) {
        this.commandService = commandService;
        this.queryService = queryService;
        this.sourceMetaClient = sourceMetaClient;
        this.classificationService = classificationService;
        this.variantSizeBackfillService = variantSizeBackfillService;
    }

    /**
     * 回填变体大小（存量：按扫描报告汇总 size_bytes）。
     *
     * @return 更新条数
     */
    @Operation(summary = "回填变体大小", description = "对 size_bytes 为空的变体，读取扫描报告汇总 files[].size 回填")
    @org.springframework.web.bind.annotation.PostMapping("/backfill-variant-size")
    public Result<Integer> backfillVariantSize() {
        return Result.ok(variantSizeBackfillService.backfill());
    }

    /**
     * 存量回填模态/任务类型（幂等，仅缺失时写入）。
     *
     * @return 更新条数
     */
    @Operation(summary = "回填基模模态/任务类型", description = "对缺失 modality/task_type 的基模依据标签/描述/家族推断补齐")
    @org.springframework.web.bind.annotation.PostMapping("/backfill-classification")
    public Result<Integer> backfillClassification() {
        return Result.ok(classificationService.backfill());
    }

    /**
     * 查询源站元数据（注册自动填充）。
     *
     * @param source   来源 hf/modelscope
     * @param repoId   仓库 ID（Org/Model）
     * @param revision 版本，可空
     * @return 归一化元数据
     */
    @Operation(summary = "查询源站版本")
    @GetMapping("/source-refs")
    public Result<List<String>> sourceRefs(
            @RequestParam(defaultValue = "hf") String source,
            @RequestParam String repoId) {
        return Result.ok(sourceMetaClient.revisions(source, repoId));
    }

    @Operation(summary = "查询源站元数据", description = "读取 HF/ModelScope 仓库信息，用于注册界面自动填充")
    @GetMapping("/source-meta")
    public Result<SourceMetaClient.SourceMeta> sourceMeta(
            @RequestParam(defaultValue = "hf") String source,
            @RequestParam String repoId,
            @RequestParam(required = false) String revision) {
        return Result.ok(sourceMetaClient.query(source, repoId, revision));
    }

    /**
     * 按来源仓库查询基模（外部导入重复检测）。
     *
     * @param source   来源 hf/modelscope
     * @param repoId   仓库 ID
     * @param revision 版本；空视为 main
     * @return 已注册基模，不存在返回 null
     */
    @Operation(summary = "来源仓库查重")
    @GetMapping("/by-source")
    public Result<BaseModelResponse> bySource(
            @RequestParam(defaultValue = "hf") String source,
            @RequestParam String repoId,
            @RequestParam(required = false) String revision) {
        return Result.ok(queryService.findBySource(source, repoId, revision)
                .map(m -> BaseModelWebAssembler.toResponse(
                        queryService.detailWithLatest(m.getId()), tenantId()))
                .orElse(null));
    }

    /**
     * 注册基模。
     *
     * @param request 注册请求
     * @return 新建基模（status=registered）
     */
    @Operation(summary = "注册基模", description = "录入名称、版本、来源、HuggingFace 路径等，初始状态 registered")
    @PostMapping
    public Result<BaseModelResponse> create(@Valid @RequestBody BaseModelCreateRequest request) {
        log.debug("[REST ENTRY] POST /api/v1/base-models name={} source={} repoId={}",
                request.name(), request.source(), request.sourceRepoId());
        BaseModel model = commandService.create(toCreateCmd(request));
        log.debug("[REST EXIT] POST /api/v1/base-models status=200 baseModelId={} status={}",
                model.getId(), model.getStatus());
        return Result.ok(BaseModelWebAssembler.toResponse(new BaseModelWithLatest(model, null), tenantId()));
    }

    /**
     * 分页查询基模。
     *
     * @param request 查询条件
     * @return 分页结果（含最近拉取任务摘要）
     */
    @Operation(summary = "分页查询基模", description = "支持关键字、家族、状态、可商用筛选")
    @GetMapping
    public Result<PageResult<BaseModelResponse>> page(@Valid BaseModelQueryRequest request) {
        BaseModelPageQuery query = new BaseModelPageQuery(
                pageOrDefault(request.page()), sizeOrDefault(request.size()),
                request.keyword(), request.family(), parseStatus(request.status()),
                request.source(), request.licenseCommercialOk(),
                request.modality(), request.taskType(), request.parameterScale(), request.weightFormat(),
                request.minVariantSize(), request.maxVariantSize(), request.taskCategory());
        PageResult<BaseModelWithLatest> page = queryService.pageWithLatest(query);
        java.util.Map<Long, com.maas.basemodel.domain.vo.AssetSummary> summaries =
                queryService.assetSummaries(page.records().stream()
                        .map(v -> v.model().getId()).toList());
        java.util.Map<Long, long[]> ranges = queryService.variantSizeRanges(
                page.records().stream().map(v -> v.model().getId()).toList());
        List<BaseModelResponse> records = page.records().stream()
                .map(view -> {
                    long[] r = ranges.get(view.model().getId());
                    return BaseModelWebAssembler.toResponse(view, tenantId(),
                            summaries.getOrDefault(view.model().getId(),
                                    com.maas.basemodel.domain.vo.AssetSummary.empty()),
                            r == null ? null : r[0], r == null ? null : r[1]);
                })
                .toList();
        return Result.ok(PageResult.of(page.page(), page.size(), page.total(), records));
    }

    /**
     * 查询基模详情。
     *
     * @param id 基模 ID
     * @return 基模详情
     */
    @Operation(summary = "查询基模详情", description = "按 ID 查询，含最近一次拉取任务摘要")
    @GetMapping("/{id}")
    public Result<BaseModelResponse> detail(
            @Parameter(description = "基模 ID") @PathVariable Long id) {
        log.debug("[REST ENTRY] GET /api/v1/base-models/{}", id);
        BaseModelWithLatest view = queryService.detailWithLatest(id);
        long[] r = queryService.variantSizeRanges(java.util.List.of(id)).get(id);
        return Result.ok(BaseModelWebAssembler.toResponse(view, tenantId(),
                queryService.assetSummary(id), r == null ? null : r[0], r == null ? null : r[1]));
    }

    /**
     * 查询基模估算元数据（P2：显存/内存估算）。
     *
     * @param id 基模 ID
     * @return 估算所需字段
     */
    @Operation(summary = "查询基模估算元数据")
    @GetMapping("/{id}/meta")
    public Result<BaseModelMetaResponse> meta(
            @Parameter(description = "基模 ID") @PathVariable Long id) {
        BaseModelWithLatest view = queryService.detailWithLatest(id);
        var m = view.model();
        return Result.ok(new BaseModelMetaResponse(m.getId(), m.getName(), m.getParameterCount(),
                m.getContextLength(), m.getNumLayers(), m.getNumKvHeads(), m.getHeadDim(),
                m.getHiddenSize(), m.getQuantFormat(), m.getWeightFormat(), m.getSizeBytes()));
    }

    /**
     * 自动提取基模元数据（从 config.json 填充估算字段）。
     *
     * @param id 基模 ID
     * @return 提取后的估算元数据
     */
    @Operation(summary = "自动提取基模元数据")
    @PostMapping("/{id}/extract-meta")
    public Result<BaseModelMetaResponse> extractMeta(
            @Parameter(description = "基模 ID") @PathVariable Long id) {
        var m = commandService.extractMeta(id);
        return Result.ok(new BaseModelMetaResponse(m.getId(), m.getName(), m.getParameterCount(),
                m.getContextLength(), m.getNumLayers(), m.getNumKvHeads(), m.getHeadDim(),
                m.getHiddenSize(), m.getQuantFormat(), m.getWeightFormat(), m.getSizeBytes()));
    }

    /**
     * 更新基模基本信息（描述性字段）。
     *
     * @param id      基模 ID
     * @param request 更新请求
     * @return 更新后的基模
     */
    @Operation(summary = "更新基模", description = "仅更新描述性字段；来源/存储/状态不可修改")
    @PutMapping("/{id}")
    public Result<BaseModelResponse> update(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Valid @RequestBody BaseModelUpdateRequest request) {
        commandService.update(id, toUpdateCmd(request));
        BaseModelWithLatest view = queryService.detailWithLatest(id);
        return Result.ok(BaseModelWebAssembler.toResponse(view, tenantId()));
    }

    /**
     * 软删除基模。
     *
     * @param id 基模 ID
     * @return 空结果
     */
    @Operation(summary = "删除基模", description = "软删除；有进行中拉取任务时返回 40902")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@Parameter(description = "基模 ID") @PathVariable Long id) {
        log.debug("[REST ENTRY] DELETE /api/v1/base-models/{}", id);
        commandService.delete(id);
        return Result.ok();
    }

    /** 当前请求租户 ID。 */
    private long tenantId() {
        return TenantContext.getTenantId();
    }

    /** 页码默认 1。 */
    private long pageOrDefault(Integer page) {
        return page == null ? 1L : page;
    }

    /** 每页默认 20。 */
    private long sizeOrDefault(Integer size) {
        return size == null ? 20L : size;
    }

    /** 解析状态；非法返回 40000。 */
    private ModelStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return ModelStatus.fromWire(status);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + status);
        }
    }

    /** 请求 → 注册命令。 */
    private BaseModelCreateCmd toCreateCmd(BaseModelCreateRequest r) {
        return new BaseModelCreateCmd(r.name(), r.family(), r.provider(), r.parameterScale(),
                r.parameterCount(), r.licenseType(), r.licenseCommercialOk(), r.contextLength(),
                r.numLayers(), r.numKvHeads(), r.headDim(), r.hiddenSize(),
                r.tokenizer(), r.chatTemplate(), r.quantFormat(), r.quantBits(), r.weightFormat(), r.source(),
                r.sourceRepoId(), r.sourceRevision(), r.mirrorEndpoint(), r.modality(), r.taskType(),
                r.tags(), r.description(), r.sizeBytes());
    }

    /** 请求 → 更新命令。 */
    private BaseModelUpdateCmd toUpdateCmd(BaseModelUpdateRequest r) {
        return new BaseModelUpdateCmd(r.name(), r.family(), r.provider(), r.parameterScale(),
                r.parameterCount(), r.licenseType(), r.licenseCommercialOk(), r.contextLength(),
                r.numLayers(), r.numKvHeads(), r.headDim(), r.hiddenSize(), r.tokenizer(),
                r.modality(), r.taskType(), r.chatTemplate(), r.tags(), r.description());
    }
}
