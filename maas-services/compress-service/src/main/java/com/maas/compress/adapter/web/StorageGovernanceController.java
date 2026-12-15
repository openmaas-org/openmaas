package com.maas.compress.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.compress.adapter.web.dto.StorageBatchCleanupRequest;
import com.maas.compress.adapter.web.dto.StorageBatchPreviewRequest;
import com.maas.compress.adapter.web.dto.StorageCleanupRequest;
import com.maas.compress.app.dto.StorageGovernanceModels.BatchPreview;
import com.maas.compress.app.dto.StorageGovernanceModels.BatchResult;
import com.maas.compress.app.dto.StorageGovernanceModels.CleanupJob;
import com.maas.compress.app.dto.StorageGovernanceModels.ConditionalCleanup;
import com.maas.compress.app.dto.StorageGovernanceModels.DryRun;
import com.maas.compress.app.dto.StorageGovernanceModels.OrphanScan;
import com.maas.compress.app.dto.StorageGovernanceModels.Overview;
import com.maas.compress.app.service.StorageBatchCleanupService;
import com.maas.compress.app.service.StorageCleanupService;
import com.maas.compress.app.service.StorageGovernanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 存储治理只读接口。 */
@Tag(name = "存储治理", description = "存储概览、孤儿前缀与清理 dry-run")
@RestController
@RequestMapping("/api/v1/compression-storage")
@RequireRole({"TENANT_ADMIN"})
public class StorageGovernanceController {

    private final StorageGovernanceService service;
    private final StorageCleanupService cleanupService;
    private final StorageBatchCleanupService batchService;

    public StorageGovernanceController(StorageGovernanceService service,
                                       StorageCleanupService cleanupService,
                                       StorageBatchCleanupService batchService) {
        this.service = service;
        this.cleanupService = cleanupService;
        this.batchService = batchService;
    }

    /** 存储概览。 */
    @Operation(summary = "存储概览")
    @GetMapping("/overview")
    public Result<Overview> overview() {
        return Result.ok(service.overview());
    }

    /** 孤儿前缀扫描（只读）。 */
    @Operation(summary = "扫描孤儿 MinIO 前缀")
    @GetMapping("/orphan-prefixes")
    public Result<OrphanScan> orphanPrefixes(
            @RequestParam(defaultValue = "200") int limit) {
        return Result.ok(service.scanOrphans(Math.max(1, Math.min(limit, 1000))));
    }

    /** 清理候选 dry-run（不删除）。 */
    @Operation(summary = "清理候选 dry-run")
    @GetMapping("/dry-run")
    public Result<DryRun> dryRun(
            @RequestParam(defaultValue = "30") int days,
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "100") int limit) {
        return Result.ok(service.dryRun(days, type, Math.max(1, Math.min(limit, 500))));
    }

    /** 提交失败 run 前缀清理请求（7 天缓冲）。 */
    @Operation(summary = "提交失败 run 前缀清理")
    @PostMapping("/cleanup/failed-run/{jobId}")
    public Result<CleanupJob> requestFailedRun(
            @PathVariable Long jobId,
            @RequestBody(required = false) StorageCleanupRequest request) {
        return Result.ok(cleanupService.requestFailedRun(
                jobId, request == null ? null : request.reason()));
    }

    /** 取消清理请求。 */
    @Operation(summary = "取消存储清理")
    @PostMapping("/cleanup/jobs/{id}/cancel")
    public Result<CleanupJob> cancel(@PathVariable Long id) {
        return Result.ok(cleanupService.cancel(id));
    }

    /** 查询清理任务。 */
    @Operation(summary = "查询存储清理任务")
    @GetMapping("/cleanup/jobs")
    public Result<java.util.List<CleanupJob>> jobs(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "50") int limit) {
        return Result.ok(cleanupService.jobs(status, limit));
    }


    /** 批量清理预览（只读）。 */
    @Operation(summary = "批量清理预览")
    @PostMapping("/cleanup/batch-preview")
    public Result<BatchPreview> batchPreview(@RequestBody StorageBatchPreviewRequest request) {
        return Result.ok(batchService.preview(
                request == null || request.candidates() == null ? java.util.List.of() : request.candidates()));
    }

    /** 批量提交清理；失败时补偿已提交请求。 */
    @Operation(summary = "批量提交清理")
    @PostMapping("/cleanup/batch")
    public Result<BatchResult> batchCleanup(
            @RequestBody StorageBatchCleanupRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.ok(batchService.submit(
                request == null || request.candidates() == null ? java.util.List.of() : request.candidates(),
                request == null ? null : request.reason(), idempotencyKey));
    }


    /** 按条件清理：自动生成候选，跳过阻断项后提交。 */
    @Operation(summary = "条件批量清理")
    @PostMapping("/cleanup/conditional")
    public Result<BatchResult> conditional(@RequestBody ConditionalCleanup request) {
        return Result.ok(batchService.conditional(request));
    }

}
