package com.maas.image.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.adapter.web.dto.BaseImageResponse;
import com.maas.image.adapter.web.dto.RegisterBaseImageRequest;
import com.maas.image.adapter.web.dto.PullTaskResponse;
import com.maas.image.app.service.BaseImageService;
import com.maas.image.app.service.ImageDispositionService;
import com.maas.image.app.service.ScannerService;
import com.maas.image.app.service.ImageProfileService;
import com.maas.image.domain.repository.ScannerTaskRepository;
import com.maas.image.adapter.web.dto.BaseImageSecurityResponse;
import com.maas.image.domain.vo.ImageSecurity;
import com.maas.image.adapter.web.dto.ImageComponentResponse;
import com.maas.image.adapter.web.dto.ImageLayerResponse;
import com.maas.image.adapter.web.dto.ImageProfileResponse;
import com.maas.image.adapter.web.dto.FeatureResponse;
import com.maas.image.domain.vo.BaseImage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** 基础镜像接口（注册/本地化/检视）。 */
@Tag(name = "基础镜像")
@RestController
@RequestMapping("/api/v1/images/base-images")
public class BaseImageController {

    private final BaseImageService service;
    private final ScannerService contentScanService;
    private final ImageProfileService profileService;
    private final ScannerTaskRepository inspectTaskRepository;
    private final ImageDispositionService dispositionService;

    public BaseImageController(BaseImageService service, ScannerService contentScanService,
                               ImageProfileService profileService,
                               ScannerTaskRepository inspectTaskRepository,
                               ImageDispositionService dispositionService) {
        this.service = service;
        this.contentScanService = contentScanService;
        this.profileService = profileService;
        this.inspectTaskRepository = inspectTaskRepository;
        this.dispositionService = dispositionService;
    }

    @Operation(summary = "分页查询基础镜像")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<PageResult<BaseImageResponse>> page(@RequestParam(defaultValue = "1") long page,
                                                      @RequestParam(defaultValue = "20") long size,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) String category) {
        var result = service.pageRows(page, size, keyword, category);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream().map(this::toLightResponse).toList()));
    }

    @Operation(summary = "注册基础镜像（拉取并本地化）")
    @RequirePermission(module = "image", action = "create")
    @PostMapping
    public Result<BaseImageResponse> register(@RequestBody RegisterBaseImageRequest request) {
        return Result.ok(toResponse(service.register(request.sourceRef(), request.name(), request.description(),
                request.labelsJson(), request.vendor(), request.accelerator(), request.category(), request.framework(),
                request.platform(), Boolean.TRUE.equals(request.recommended()), request.digest())));
    }

    @Operation(summary = "基础镜像详情")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}")
    public Result<BaseImageResponse> get(@PathVariable Long id) {
        return Result.ok(toResponse(service.get(id)));
    }

    @Operation(summary = "异步拉取到本地仓库")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/pull")
    public Result<Long> pull(@PathVariable Long id,
                             @RequestBody(required = false) java.util.Map<String, Object> body) {
        boolean force = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("force", "false")));
        return Result.ok(service.pull(id, force));
    }

    @Operation(summary = "拉取预览（上游 vs 当前摘要）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/pull-preview")
    public Result<com.maas.image.app.service.ImagePullService.PullPreview> pullPreview(@PathVariable Long id) {
        return Result.ok(service.pullPreview(id));
    }

    @Operation(summary = "暂停拉取")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/pause")
    public Result<Void> pause(@PathVariable Long id) {
        service.pausePull(id);
        return Result.ok();
    }

    @Operation(summary = "批量异步拉取")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pull")
    public Result<String> pullBatch(@RequestBody java.util.Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        java.util.List<Long> ids = (java.util.List<Long>) body.get("ids");
        boolean force = Boolean.parseBoolean(String.valueOf(body.getOrDefault("force", "false")));
        return Result.ok(service.pullBatch(ids, force));
    }

    @Operation(summary = "批量暂停拉取")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pause-batch")
    public Result<Integer> pauseBatch(@RequestBody java.util.Map<String, java.util.List<Long>> body) {
        return Result.ok(service.pauseBatch(body.get("ids")));
    }

    @Operation(summary = "拉取任务列表（队列）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/pull-tasks")
    public Result<java.util.List<PullTaskResponse>> pullTasks(@RequestParam(required = false) String status,
                                                              @RequestParam(required = false) String batchId,
                                                              @RequestParam(defaultValue = "50") int limit) {
        java.util.List<com.maas.image.domain.vo.ImagePullTask> tasks = service.listPullTasks(status, batchId, limit);
        java.util.Map<Long, com.maas.image.domain.vo.BaseImage> images = service.findBaseImages(
                tasks.stream().map(com.maas.image.domain.vo.ImagePullTask::baseImageId).toList());
        java.util.Map<Long, String[]> executors = service.pullTaskExecutors(
                tasks.stream().map(com.maas.image.domain.vo.ImagePullTask::id).toList());
        return Result.ok(tasks.stream()
                .map(t -> {
                    com.maas.image.domain.vo.BaseImage img = images.get(t.baseImageId());
                    String[] ex = executors.getOrDefault(t.id(), new String[]{null, null});
                    return new PullTaskResponse(t.id(), t.baseImageId(), t.batchId(), t.status(), t.totalBytes(),
                            t.doneBytes(), t.errorMessage(), t.attempts(), t.maxAttempts(), t.retryAfter(),
                            t.createdAt(), t.finishedAt(),
                            img == null ? null : img.name(),
                            img == null ? null : img.repository(),
                            img == null ? null : img.tag(),
                            img == null ? null : img.sourceRef(),
                            ex[0], ex[1]);
                })
                .toList());
    }

    @Operation(summary = "清理已结束拉取任务")
    @RequirePermission(module = "image", action = "update")
    @DeleteMapping("/pull-tasks")
    public Result<Integer> cleanupPullTasks(@RequestParam(defaultValue = "false") boolean hard) {
        return Result.ok(service.cleanupPullTasks(hard));
    }

    @Operation(summary = "重试拉取任务")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pull-tasks/{taskId}/retry")
    public Result<Void> retryPullTask(@PathVariable Long taskId) {
        service.retryPullTask(taskId);
        return Result.ok();
    }

    @Operation(summary = "批量重试拉取任务")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pull-tasks/retry")
    public Result<Integer> retryPullTasks(@RequestBody java.util.Map<String, java.util.List<Long>> body) {
        return Result.ok(service.retryTasks(body.get("ids")));
    }

    @Operation(summary = "批量暂停拉取任务")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pull-tasks/pause")
    public Result<Integer> pausePullTasks(@RequestBody java.util.Map<String, java.util.List<Long>> body) {
        return Result.ok(service.pauseTasks(body.get("ids")));
    }

    @Operation(summary = "批量取消拉取任务")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pull-tasks/cancel")
    public Result<Integer> cancelPullTasks(@RequestBody java.util.Map<String, java.util.List<Long>> body) {
        return Result.ok(service.cancelTasks(body.get("ids")));
    }

    @Operation(summary = "清理所选/全部任务（hard=彻底）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pull-tasks/cleanup")
    public Result<Integer> cleanupSelectedPullTasks(@RequestBody(required = false) java.util.Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        java.util.List<Long> ids = body == null ? null
                : (java.util.List<Long>) body.get("ids");
        boolean hard = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("hard", "false")));
        return Result.ok(service.cleanupTasks(ids, hard));
    }

    @Operation(summary = "取消拉取")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/cancel-pull")
    public Result<Void> cancelPull(@PathVariable Long id) {
        service.cancelPull(id);
        return Result.ok();
    }

    @Operation(summary = "重新本地化（兼容：等同拉取）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/mirror")
    public Result<BaseImageResponse> mirror(@PathVariable Long id) {
        service.pull(id);
        return Result.ok(toResponse(service.get(id)));
    }

    @Operation(summary = "结构检视")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/scan")
    public Result<BaseImageResponse> scan(@PathVariable Long id) {
        if (service.get(id).artifact()) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "数据制品（非容器镜像）不支持结构分析");
        }
        service.scan(id);
        return Result.ok(toResponse(service.get(id)));
    }


    @Operation(summary = "镜像特征")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/features")
    public Result<java.util.List<FeatureResponse>> features(@PathVariable Long id) {
        return Result.ok(profileService.features("base", id).stream()
                .map(f -> new FeatureResponse(f.key(), f.value(), f.kind(), f.source())).toList());
    }

    @Operation(summary = "按特征筛选基础镜像")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/features/search")
    public Result<java.util.List<BaseImageResponse>> searchByFeature(@RequestParam String key,
                                                                     @RequestParam(required = false) String value) {
        var ids = profileService.profileIdsByFeature(key, value);
        return Result.ok(service.byIds(ids).stream().map(this::toResponse).toList());
    }

    @Operation(summary = "按特征组合匹配基础镜像")
    @RequirePermission(module = "image", action = "read")
    @PostMapping("/match")
    public Result<java.util.List<BaseImageResponse>> match(@RequestBody java.util.Map<String, String> requirements) {
        java.util.Set<Long> acc = null;
        for (var e : requirements.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank()) {
                continue;
            }
            var ids = new java.util.HashSet<>(profileService.profileIdsByFeature(e.getKey(),
                    e.getValue() == null || e.getValue().isBlank() ? null : e.getValue()));
            acc = acc == null ? ids : (acc.retainAll(ids) ? acc : acc);
        }
        if (acc == null) {
            return Result.ok(java.util.List.of());
        }
        return Result.ok(service.byIds(new java.util.ArrayList<>(acc)).stream().map(this::toResponse).toList());
    }

    @Operation(summary = "结构档案")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/profile")
    public Result<ImageProfileResponse> profile(@PathVariable Long id) {
        return Result.ok(profileResponse(id));
    }

    @Operation(summary = "构件分页")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/components")
    public Result<PageResult<ImageComponentResponse>> components(@PathVariable Long id,
                                                                 @RequestParam(defaultValue = "1") long page,
                                                                 @RequestParam(defaultValue = "20") long size,
                                                                 @RequestParam(required = false) String keyword) {
        var profile = profileService.find("base", id).orElse(null);
        if (profile == null) {
            return Result.ok(PageResult.of(page, size, 0, java.util.List.of()));
        }
        var res = profileService.components(profile.id(), page, size, keyword);
        return Result.ok(PageResult.of(res.page(), res.size(), res.total(),
                res.records().stream().map(c -> new ImageComponentResponse(c.name(), c.version(), c.type(),
                        c.license(), c.purl(), c.source(), c.ecosystem(), c.category())).toList()));
    }

    private ImageProfileResponse profileResponse(Long id) {
        var profile = profileService.find("base", id).orElse(null);
        var detail = detail(id);
        if (profile == null) {
            return new ImageProfileResponse(detail[0], detail[1], null, null, null, null, null, null, null,
                    detail[2], detail[3], "none", null, null, null, 0, java.util.List.of());
        }
        var layers = profileService.layers(profile.id()).stream()
                .map(l -> new ImageLayerResponse(l.seq(), l.digest(), l.sizeBytes(), l.mediaType(),
                        l.createdBy(), l.emptyLayer())).toList();
        return new ImageProfileResponse(profile.repository(), profile.digest(), profile.mediaType(), profile.os(),
                profile.architecture(), profile.variant(), profile.sizeBytes(), profile.layerCount(),
                profile.configJson(), profile.sourceRef(), profile.localRef(), profile.scanStatus(),
                profile.scanner(), profile.publishedAt(), profile.scannedAt(),
                profileService.components(profile.id(), 1, 1, null).total(), layers);
    }

    /** 档案缺失时回退主体基本信息：[repository, digest, sourceRef, localRef]。 */
    private String[] detail(Long id) {
        BaseImage b = service.get(id);
        return new String[]{b.repository(), b.digest() != null ? b.digest() : b.tag(), b.sourceRef(), b.localRef()};
    }


    @Operation(summary = "触发构件/漏洞扫描（builder 执行）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/content-scan")
    public Result<Long> contentScan(@PathVariable Long id) {
        BaseImage image = service.get(id);
        if (image.artifact()) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "数据制品（非容器镜像）不支持安全扫描");
        }
        if (image.repository() == null || image.repository().isBlank()) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "镜像未本地化，无法扫描");
        }
        String reference = com.maas.image.app.support.ScanReference.of(image);
        if (reference == null) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "缺少可扫描的摘要/标签");
        }
        return Result.ok(contentScanService.create("base", id, image.repository(), reference));
    }

    @Operation(summary = "安全扫描结果（漏洞明细与统计）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/security")
    public Result<BaseImageSecurityResponse> security(@PathVariable Long id) {
        ImageSecurity sec = contentScanService.security("base", id);
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (String s : new String[]{"CRITICAL", "HIGH", "MEDIUM", "LOW"}) {
            counts.put(s, 0);
        }
        for (var v : sec.vulnerabilities()) {
            String sev = v.severity() == null ? "" : v.severity().toUpperCase();
            if (counts.containsKey(sev)) {
                counts.put(sev, counts.get(sev) + 1);
            }
        }
        return Result.ok(new BaseImageSecurityResponse(sec.status(), sec.scannedAt(),
                componentCount(id), counts, sec.vulnerabilities()));
    }

    @Operation(summary = "拉取过程日志（增量）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/pull-logs")
    public Result<java.util.List<com.maas.image.domain.vo.ImagePullLog>> pullLogs(
            @PathVariable Long id,
            @RequestParam(required = false) Long afterId,
            @RequestParam(defaultValue = "300") int limit) {
        return Result.ok(service.listPullLogs(id, afterId, limit));
    }

    @Operation(summary = "仓内原地迁移到新命名路径")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/relocate")
    public Result<BaseImageResponse> relocate(@PathVariable Long id,
                                               @RequestParam(defaultValue = "false") boolean pruneOld) {
        return Result.ok(toResponse(service.relocate(id, pruneOld)));
    }

    @Operation(summary = "批量仓内迁移")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/relocate-all")
    public Result<BaseImageService.RelocateReport> relocateAll(@RequestBody(required = false) java.util.Map<String, Object> body) {
        boolean dryRun = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("dryRun", "false")));
        boolean pruneOld = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("pruneOld", "false")));
        return Result.ok(service.relocateAll(dryRun, pruneOld));
    }

    @Operation(summary = "校验本地仓库可用性")
    @RequirePermission(module = "image", action = "read")
    @PostMapping("/{id}/verify-local")
    public Result<BaseImageResponse> verifyLocal(@PathVariable Long id) {
        return Result.ok(toResponse(service.verifyLocal(id)));
    }

    @Operation(summary = "删除基础镜像")
    @RequirePermission(module = "image", action = "delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok();
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    /** 解析平台 JSON 为列表。 */
    private java.util.List<String> parsePlatforms(String json) {
        if (json == null || json.isBlank()) {
            return java.util.List.of();
        }
        try {
            return MAPPER.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<>() {
            });
        } catch (Exception ex) {  // noqa: BLE001
            return java.util.List.of();
        }
    }

    /** 列表轻量映射（单表 + 冗余列，无额外查询）。 */
    private BaseImageResponse toLightResponse(com.maas.image.domain.vo.BaseImageListRow b) {
        return new BaseImageResponse(b.id(), b.name(), b.digest(), b.repository(), b.tag(), b.sourceRef(),
                b.localRef(), b.sizeBytes(), b.description(), b.labelsJson(), b.source(), b.license(),
                b.lastUpdated(), b.platformsJson(), b.vendor(), b.accelerator(), b.status(),
                b.category(), b.framework(), b.platform(), b.recommended(), b.pullStatus(),
                b.progressDoneBytes(), b.progressTotalBytes(), b.catalogVersion(),
                b.lockedDigest(), b.publishedAt(), b.localAvailable(), parsePlatforms(b.platformsJson()),
                b.scannedAt(), b.createdAt(), b.updatedAt(),
                b.contentScanStatus(), b.contentScanAt(), b.scanStatus(),
                b.componentCount() == null ? 0L : b.componentCount(),
                null, null, null, b.artifact());
    }

    private BaseImageResponse toResponse(BaseImage b) {
        return new BaseImageResponse(b.id(), b.name(), b.digest(), b.repository(), b.tag(), b.sourceRef(),
                b.localRef(), b.sizeBytes(), b.description(), b.labelsJson(), b.source(), b.license(),
                b.lastUpdated(), b.platformsJson(), b.vendor(), b.accelerator(), b.status(),
                b.category(), b.framework(), b.platform(), b.recommended(), b.pullStatus(),
                b.progressDoneBytes(), b.progressTotalBytes(), b.catalogVersion(),
                b.lockedDigest(), b.publishedAt(), b.localAvailable(), parsePlatforms(b.platformsJson()),
                structureScanAt(b.id(), b.scannedAt()), b.createdAt(), b.updatedAt(),
                contentScanStatus(b.id()), contentScanAt(b.id()), contentScanResult(b.id()),
                componentCount(b.id()), contentScanError(b.id()),
                contentScanTaskId(b.id()), contentScanStartedAt(b.id()), isArtifact(b.id()));
    }

    /** 是否数据制品（非容器镜像）。 */
    private boolean isArtifact(Long baseId) {
        return service.get(baseId).artifact();
    }

    /** 结构分析时间（优先取 profile.scannedAt，回退 base_image.scannedAt）。 */
    private java.time.OffsetDateTime structureScanAt(Long baseId, java.time.OffsetDateTime fallback) {
        return profileService.find("base", baseId).map(p -> p.scannedAt()).orElse(fallback);
    }

    /** 最新安全扫描状态（仅 full 任务；无则 none）。 */
    private String contentScanStatus(Long baseId) {
        return inspectTaskRepository.findLatestBySubjectAndType("base", baseId, "full")
                .map(t -> t.status()).orElse("none");
    }

    /** 最新安全扫描时间。 */
    private java.time.OffsetDateTime contentScanAt(Long baseId) {
        return inspectTaskRepository.findLatestBySubjectAndType("base", baseId, "full")
                .map(t -> t.finishedAt() != null ? t.finishedAt()
                        : (t.startedAt() != null ? t.startedAt() : t.createdAt()))
                .orElse(null);
    }

    /** 安全扫描活动任务 ID（pending/running）。 */
    private Long contentScanTaskId(Long baseId) {
        return contentScanService.activeTaskId("base", baseId);
    }

    /** 安全扫描开始时间（活动任务）。 */
    private java.time.OffsetDateTime contentScanStartedAt(Long baseId) {
        return inspectTaskRepository.findActiveBySubject("base", baseId)
                .map(t -> t.startedAt() != null ? t.startedAt() : t.createdAt()).orElse(null);
    }

    /** 安全扫描失败原因（最近一次 full 任务失败时）。 */
    private String contentScanError(Long baseId) {
        return inspectTaskRepository.findLatestBySubjectAndType("base", baseId, "full")
                .filter(t -> "failed".equals(t.status())).map(t -> t.errorMessage()).orElse(null);
    }

    /** 安全扫描结果（image_scan.status：scanned/flagged）。 */
    private String contentScanResult(Long baseId) {
        return contentScanService.scanStatus("base", baseId);
    }

    /** 构件数量（SBOM 入库）。 */
    private long componentCount(Long baseId) {
        return profileService.find("base", baseId)
                .map(p -> profileService.components(p.id(), 1, 1, null).total()).orElse(0L);
    }

    /** 处置结果（M2-a）。 */
    @Operation(summary = "基础镜像处置结果")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/disposition")
    public Result<java.util.Map<String, Object>> disposition(@PathVariable Long id) {
        return Result.ok(dispositionService.baseDisposition(id));
    }

    /** 豁免阻断（M2-a）。 */
    @Operation(summary = "豁免基础镜像处置阻断")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/waiver")
    public Result<Void> waiver(@PathVariable Long id, @RequestBody(required = false) java.util.Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        dispositionService.waive("base", id, reason, "admin");
        return Result.ok(null);
    }
}
