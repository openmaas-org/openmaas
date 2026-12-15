/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.dataset.adapter.web.dto.DatasetCreateRequest;
import com.maas.dataset.adapter.web.dto.DatasetPreviewResponse;
import com.maas.dataset.adapter.web.dto.DatasetQueryRequest;
import com.maas.dataset.adapter.web.dto.DatasetResponse;
import com.maas.dataset.adapter.web.dto.DatasetUpdateRequest;
import com.maas.dataset.app.dto.DatasetCreateCmd;
import com.maas.dataset.app.dto.DatasetPageQuery;
import com.maas.dataset.app.dto.DatasetUpdateCmd;
import com.maas.dataset.app.service.DatasetCommandService;
import com.maas.dataset.app.service.DatasetPreviewService;
import com.maas.dataset.app.service.DatasetQueryService;
import com.maas.dataset.app.service.DatasetUploadService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.vo.DataFormat;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.DatasetStatus;
import com.maas.dataset.domain.vo.TaskType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * 数据集管理接口。
 *
 * <p>分层：adapter/web。仅做参数校验与协议转换，业务编排在 app 层；租户由 X-Tenant-Id 解析。</p>
 */
@Tag(name = "数据集管理", description = "数据集的注册、查询、更新、软删")
@RestController
@RequestMapping("/api/v1/datasets")
@RequirePermission(module = "dataset", action = "read")
public class DatasetController {

    private static final Logger log = LoggerFactory.getLogger(DatasetController.class);

    private final DatasetCommandService commandService;
    private final DatasetQueryService queryService;
    private final DatasetUploadService uploadService;
    private final DatasetPreviewService previewService;
    private final com.maas.dataset.app.service.DatasetRowCountBackfillService rowCountBackfillService;
    private final com.maas.dataset.app.service.DatasetReferenceGuard referenceGuard;

    public DatasetController(com.maas.dataset.app.service.DatasetReferenceGuard referenceGuard,
                             com.maas.dataset.app.service.DatasetRowCountBackfillService rowCountBackfillService,
                             DatasetCommandService commandService,
                             DatasetQueryService queryService,
                             DatasetUploadService uploadService,
                             DatasetPreviewService previewService) {
        this.referenceGuard = referenceGuard;
        this.rowCountBackfillService = rowCountBackfillService;
        this.commandService = commandService;
        this.queryService = queryService;
        this.uploadService = uploadService;
        this.previewService = previewService;
    }

    /**
     * 注册数据集。
     *
     * @param request 注册请求
     * @return 新建数据集（status=created）
     */
    @Operation(summary = "注册数据集", description = "录入名称、任务类型、格式、版本等元信息，初始状态 created")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping
    public Result<DatasetResponse> create(@Valid @RequestBody DatasetCreateRequest request) {
        log.debug("[REST ENTRY] POST /api/v1/datasets name={} taskType={} format={}",
                request.name(), request.taskType(), request.format());
        Dataset dataset = commandService.create(toCreateCmd(request));
        log.debug("[REST EXIT] POST /api/v1/datasets status=200 datasetId={} status={}",
                dataset.getId(), dataset.getStatus());
        return Result.ok(toResponse(dataset));
    }

    /**
     * 分页查询数据集。
     *
     * @param request 查询条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询数据集", description = "支持关键字、任务类型、状态筛选")
    @GetMapping
    public Result<PageResult<DatasetResponse>> page(@Valid DatasetQueryRequest request) {
        DatasetPageQuery query = new DatasetPageQuery(
                pageOrDefault(request.page()), sizeOrDefault(request.size()),
                request.keyword(), parseTaskType(request.taskType()), parsePurpose(request.purpose()),
                parseStatus(request.status()), request.modality(), request.origin(), request.format(),
                request.minSizeBytes(), request.maxSizeBytes(), request.minRowCount(), request.maxRowCount(),
                Boolean.TRUE.equals(request.latestOnly()));
        PageResult<Dataset> page = queryService.page(query);
        java.util.Map<Long, com.maas.dataset.domain.entity.DatasetImportTask> latest =
                queryService.latestImports(page.records().stream()
                        .map(Dataset::getId).toList());
        List<DatasetResponse> records = page.records().stream()
                .map(dataset -> toResponse(dataset, latest.get(dataset.getId())))
                .toList();
        return Result.ok(PageResult.of(page.page(), page.size(), page.total(), records));
    }

    /**
     * 查询数据集详情。
     *
     * @param id 数据集 ID
     * @return 数据集详情
     */
    @Operation(summary = "查询数据集详情", description = "按 ID 查询")
    @GetMapping("/{id}")
    public Result<DatasetResponse> detail(@Parameter(description = "数据集 ID") @PathVariable Long id) {
        Dataset dataset = queryService.detail(id);
        return Result.ok(toResponse(dataset, queryService.latestImport(id)));
    }

    /**
     * 更新数据集描述性字段。
     *
     * @param id      数据集 ID
     * @param request 更新请求
     * @return 更新后的数据集
     */
    @Operation(summary = "更新数据集", description = "仅更新描述性字段；名称/版本/存储/状态不可修改")
    @RequirePermission(module = "dataset", action = "upload")
    @PutMapping("/{id}")
    public Result<DatasetResponse> update(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Valid @RequestBody DatasetUpdateRequest request) {
        Dataset dataset = commandService.update(id, new DatasetUpdateCmd(
                request.displayName(), request.description(), parseTaskType(request.taskType()),
                request.modality(), parseFormat(request.format()), request.schemaJson(),
                parsePurpose(request.purpose()), request.leakageGroup(),
                request.licenseJson(), request.tags(), request.splitJson(), request.provenanceJson()));
        return Result.ok(toResponse(dataset));
    }

    /**
     * 发布数据版本。
     *
     * @param id 数据集版本 ID
     * @return 发布后的数据集
     */
    @Operation(summary = "发布数据集版本", description = "发布后内容不可原地修改")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/release")
    public Result<DatasetResponse> release(@Parameter(description = "数据集版本 ID") @PathVariable Long id) {
        Dataset dataset = commandService.release(id);
        return Result.ok(toResponse(dataset));
    }

    /** 撤回已发布版本。 */
    @Operation(summary = "撤回数据版本", description = "撤回后不可再被新任务使用")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/withdraw")
    public Result<DatasetResponse> withdraw(@Parameter(description = "数据集版本 ID") @PathVariable Long id,
                                            @RequestBody(required = false) java.util.Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        return Result.ok(toResponse(commandService.withdraw(id, reason)));
    }

    /** 恢复已撤回版本。 */
    @Operation(summary = "恢复数据版本", description = "仅已撤回的可用版本允许恢复")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/restore")
    public Result<DatasetResponse> restore(@Parameter(description = "数据集版本 ID") @PathVariable Long id) {
        return Result.ok(toResponse(commandService.restore(id)));
    }

    /**
     * 冻结金标/保真集。
     *
     * @param id 数据集 ID
     * @return 冻结后的数据集
     */
    @Operation(summary = "冻结数据集", description = "冻结金标/保真集，冻结后不可静默覆盖")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/freeze")
    public Result<DatasetResponse> freeze(@Parameter(description = "数据集 ID") @PathVariable Long id) {
        Dataset dataset = commandService.freeze(id);
        return Result.ok(toResponse(dataset));
    }

    /**
     * 软删除数据集。
     *
     * @param id 数据集 ID
     * @return 空结果
     */
    @Operation(summary = "删除数据集", description = "软删除")
    @RequirePermission(module = "dataset", action = "delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@Parameter(description = "数据集 ID") @PathVariable Long id) {
        commandService.delete(id);
        return Result.ok();
    }

    /**
     * 上传数据集文件（multipart）。
     *
     * <p>上传到 MinIO 后按格式校验，最终状态 available 或 invalid。</p>
     *
     * @param id   数据集 ID
     * @param file 文件
     * @return 更新后的数据集
     * @throws IOException 读取文件失败
     */
    @Operation(summary = "上传数据集文件", description = "multipart 上传到 MinIO 并按 JSONL/CSV 校验，回写行数与状态")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping(value = "/{id}/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<DatasetResponse> upload(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Parameter(description = "数据文件") @RequestParam("file") MultipartFile file) throws IOException {
        log.debug("[REST ENTRY] POST /api/v1/datasets/{}/upload filename={} size={} contentType={}",
                id, file.getOriginalFilename(), file.getSize(), file.getContentType());
        Dataset dataset = uploadService.upload(id, file.getOriginalFilename(),
                file.getInputStream(), file.getSize(), file.getContentType());
        log.debug("[REST EXIT] POST /api/v1/datasets/{}/upload status=200 status={} rowCount={}",
                id, dataset.getStatus(), dataset.getRowCount());
        return Result.ok(toResponse(dataset));
    }

    /**
     * 重新校验已上传文件。
     *
     * @param id 数据集 ID
     * @return 更新后的数据集
     */
    @Operation(summary = "校验数据集", description = "从 MinIO 读回文件重新校验，回写行数与状态")
    @RequirePermission(module = "dataset", action = "read")
    @PostMapping("/{id}/validate")
    public Result<DatasetResponse> validate(@Parameter(description = "数据集 ID") @PathVariable Long id) {
        log.debug("[REST ENTRY] POST /api/v1/datasets/{}/validate", id);
        Dataset dataset = uploadService.validate(id);
        log.debug("[REST EXIT] POST /api/v1/datasets/{}/validate status=200 status={} rowCount={}",
                id, dataset.getStatus(), dataset.getRowCount());
        return Result.ok(toResponse(dataset));
    }

    /**
     * 查询同名数据集的所有版本（版本倒序）。
     *
     * @param name 数据集名
     * @return 版本列表
     */
    @Operation(summary = "查询数据集版本列表", description = "按名称返回全部版本，版本倒序，含 isLatest 标记")
    @GetMapping("/versions")
    public Result<List<DatasetResponse>> versions(
            @Parameter(description = "数据集名") @RequestParam("name") String name) {
        List<DatasetResponse> list = queryService.listVersions(name).stream()
                .map(dataset -> toResponse(dataset))
                .toList();
        return Result.ok(list);
    }

    /**
     * 查询同名数据集的最新版本。
     *
     * @param name 数据集名
     * @return 最新版本
     */
    @Operation(summary = "查询最新版本", description = "按名称返回 isLatest 的版本")
    @GetMapping("/latest")
    public Result<DatasetResponse> latest(
            @Parameter(description = "数据集名") @RequestParam("name") String name) {
        return Result.ok(DatasetWebAssembler.toResponse(queryService.latest(name), tenantId()));
    }

    /**
     * 基于现有版本创建下一版本。
     *
     * @param id 当前版本数据集 ID
     * @return 新版本数据集（status=created，需重新上传）
     */
    @Operation(summary = "创建下一版本", description = "复制元信息生成 version+1，置为最新，需重新上传文件")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/versions")
    public Result<DatasetResponse> createNextVersion(
            @Parameter(description = "当前版本数据集 ID") @PathVariable Long id) {
        Dataset dataset = commandService.createNextVersion(id);
        return Result.ok(toResponse(dataset));
    }

    /**
     * 预览数据集前 N 行。
     *
     * @param id    数据集 ID
     * @param limit 行数，默认 5，最大 100
     * @return 预览结果
     */
    @Operation(summary = "预览数据", description = "从 MinIO 读回前 N 行；JSONL 返回对象行，CSV 返回表头+行")
    @GetMapping("/{id}/preview")
    public Result<DatasetPreviewResponse> preview(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Parameter(description = "行数，默认 5") @RequestParam(value = "limit", defaultValue = "5") int limit) {
        if (true) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.FORBIDDEN,
                    "该接口已迁移至文件内容服务（file-service）：/api/v1/files/**");
        }

        Dataset dataset = queryService.detail(id);
        DatasetPreviewService.PreviewResult result = previewService.preview(id, limit);
        String format = dataset.getFormat() == null ? null : dataset.getFormat().wire();
        log.debug("[REST ENTRY/EXIT] GET /api/v1/datasets/{}/preview limit={} rows={}",
                id, limit, result.rows().size());
        return Result.ok(new DatasetPreviewResponse(format, result.columns(), result.rows(), result.truncated()));
    }

    /** 数据集 → 响应（附带最近导入仓库 ID；无最近任务）。 */
    private DatasetResponse toResponse(Dataset dataset) {
        return toResponse(dataset, null);
    }

    /** 数据集 → 响应（附带最近导入任务，仓库 ID 优先注册值）。 */
    private DatasetResponse toResponse(Dataset dataset,
                                       com.maas.dataset.domain.entity.DatasetImportTask latestImport) {
        String repoId = dataset.getSourceRepoId();
        if (repoId != null && repoId.isBlank()) {
            repoId = null;
        }
        return DatasetWebAssembler.toResponse(dataset, repoId, latestImport, tenantId());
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

    /** 解析任务类型；非法返回 40000。 */
    private TaskType parseTaskType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return TaskType.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法任务类型: " + value);
        }
    }

    /** 解析数据用途；非法返回 40000。 */
    private DatasetPurpose parsePurpose(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return DatasetPurpose.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法数据用途: " + value);
        }
    }

    /** 解析状态；非法返回 40000。 */
    private DatasetStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return DatasetStatus.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + value);
        }
    }

    /** 请求 → 注册命令。 */
    private DatasetCreateCmd toCreateCmd(DatasetCreateRequest r) {
        return new DatasetCreateCmd(r.name(), r.displayName(), parseTaskType(r.taskType()), r.modality(),
                parseFormat(r.format()), r.schemaJson(), r.version(), r.labelStudioProjectId(),
                r.annotationStatus(), r.origin(), r.sourceRepoId(), r.description(),
                parsePurpose(r.purpose()), r.leakageGroup(), r.visibility(), r.licenseJson(), r.tags());
    }

    /** 解析文件格式；非法返回 40000。 */
    private DataFormat parseFormat(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return DataFormat.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法文件格式: " + value);
        }
    }

    /**
     * 回填数据集行数（对 row_count 为空且可用的文本类数据集按行数统计）。
     *
     * @return 更新条数
     */
    @Operation(summary = "回填数据集行数")
    @org.springframework.web.bind.annotation.PostMapping("/backfill-row-count")
    public Result<Integer> backfillRowCount() {
        return Result.ok(rowCountBackfillService.backfill());
    }

    /**
     * 引用守卫查询：是否存在由其派生的数据集（供 GC/删除前置校验）。
     *
     * @param id 数据集 ID
     * @return 引用状态
     */
    @Operation(summary = "数据集引用守卫")
    @org.springframework.web.bind.annotation.GetMapping("/{id}/reference-guard")
    public Result<java.util.Map<String, Object>> referenceGuard(@PathVariable Long id) {
        return Result.ok(referenceGuard.describe(id));
    }
}
