package com.maas.image.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.adapter.web.dto.ImageArtifactDetailResponse;
import com.maas.image.adapter.web.dto.ImageArtifactResponse;
import com.maas.image.app.service.ImageArtifactService;
import com.maas.image.app.service.ScannerService;
import com.maas.image.app.service.ImageProfileService;
import com.maas.image.app.service.LocalRegistryProbe;
import com.maas.image.app.service.ImageInspectionService;
import com.maas.image.app.service.ArtifactEventService;
import com.maas.image.app.service.ImageDispositionService;
import com.maas.image.app.service.ImageRollbackService;
import com.maas.image.domain.repository.ScannerTaskRepository;
import com.maas.image.adapter.web.dto.LocalStatusResponse;
import com.maas.image.adapter.web.dto.ImageComponentResponse;
import com.maas.image.adapter.web.dto.ImageLayerResponse;
import com.maas.image.adapter.web.dto.ImageProfileResponse;
import com.maas.image.adapter.web.dto.FeatureResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** 镜像产物接口。 */
@Tag(name = "镜像产物")
@RestController
@RequestMapping("/api/v1/images/artifacts")
public class ImageArtifactController {

    private final ImageArtifactService service;
    private final ScannerService contentScanService;
    private final ImageProfileService profileService;
    private final LocalRegistryProbe probe;
    private final ImageInspectionService inspectionService;
    private final ArtifactEventService eventService;
    private final ScannerTaskRepository scanTaskRepository;
    private final ImageDispositionService dispositionService;
    private final ImageRollbackService rollbackService;

    public ImageArtifactController(ImageArtifactService service, ScannerService contentScanService,
                                   ImageProfileService profileService, LocalRegistryProbe probe,
                                   ImageInspectionService inspectionService,
                                   ArtifactEventService eventService,
                                   ScannerTaskRepository scanTaskRepository,
                                   ImageDispositionService dispositionService,
                                   ImageRollbackService rollbackService) {
        this.service = service;
        this.contentScanService = contentScanService;
        this.profileService = profileService;
        this.probe = probe;
        this.inspectionService = inspectionService;
        this.eventService = eventService;
        this.scanTaskRepository = scanTaskRepository;
        this.dispositionService = dispositionService;
        this.rollbackService = rollbackService;
    }

    @Operation(summary = "分页查询镜像产物")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<PageResult<ImageArtifactResponse>> page(@RequestParam(defaultValue = "1") long page,
                                                          @RequestParam(defaultValue = "20") long size,
                                                          @RequestParam(required = false) String keyword,
                                                          @RequestParam(required = false) String sort,
                                                          @RequestParam(required = false) Long from,
                                                          @RequestParam(required = false) Long to,
                                                          @RequestParam(required = false) Long buildId,
                                                          @RequestParam(defaultValue = "false") boolean probe) {
        java.time.OffsetDateTime fromTs = from == null ? null
                : java.time.OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(from), java.time.ZoneId.systemDefault());
        java.time.OffsetDateTime toTs = to == null ? null
                : java.time.OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(to), java.time.ZoneId.systemDefault());
        var result = service.page(keyword, sort, fromTs, toTs, buildId, page, size);
        java.util.Map<Long, Boolean> availability = probe
                ? result.records().parallelStream().collect(java.util.stream.Collectors.toMap(
                        a -> a.id(), a -> this.probe.probe(a.repository(), a.digest()).available()))
                : java.util.Map.of();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream()
                        .map(a -> new ImageArtifactResponse(a.id(), a.buildId(), a.repository(), a.digest(),
                                a.sizeBytes(), a.builtAt(), a.signed(), a.hasSbom(), a.componentCount(),
                                a.critical(), a.high(), a.medium(), a.low(),
                                probe ? availability.get(a.id()) : null, a.tag()))
                        .toList()));
    }

    @Operation(summary = "批量探测产物可用性（后台异步用）",
            description = "ids 逗号分隔；并行探测并对结果做 TTL 缓存，避免阻塞列表首屏")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/probe")
    public Result<java.util.Map<String, Boolean>> probeBatch(@org.springframework.web.bind.annotation.RequestParam String ids) {
        java.util.Map<String, Boolean> out = new java.util.LinkedHashMap<>();
        java.util.Arrays.stream(ids.split(","))
                .map(String::trim).filter(x -> !x.isEmpty())
                .parallel()
                .forEach(raw -> {
                    try {
                        var a = service.get(Long.valueOf(raw));
                        boolean ok = this.probe.probe(a.repository(), a.digest()).available();
                        synchronized (out) {
                            out.put(String.valueOf(a.id()), ok);
                        }
                    } catch (Exception ignored) {
                        // 单条失败忽略
                    }
                });
        return Result.ok(out);
    }

    @Operation(summary = "按镜像引用解析产物（热点链接定位）", description = "ref=仓库[:tag]，返回最近匹配的产物 id/digest/tag")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/resolve")
    public Result<java.util.Map<String, Object>> resolve(@org.springframework.web.bind.annotation.RequestParam String ref) {
        String repo = ref;
        String tag = null;
        int at = repo.indexOf('@');          // 兼容 repo:tag@digest
        if (at > 0) {
            repo = repo.substring(0, at);
        }
        int colon = ref.lastIndexOf(':');
        int slash = ref.lastIndexOf('/');
        if (colon > slash) {
            repo = ref.substring(0, colon);
            tag = ref.substring(colon + 1);
        }
        var view = service.resolveByRepoTag(repo, tag)
                .orElseThrow(() -> new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.NOT_FOUND, "镜像产物不存在"));
        return Result.ok(java.util.Map.of(
                "id", view.id(),
                "repository", view.repository(),
                "tag", view.tag() == null ? "" : view.tag(),
                "digest", view.digest() == null ? "" : view.digest()));
    }

    @Operation(summary = "查询镜像产物详情")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}")
    public Result<ImageArtifactDetailResponse> get(@PathVariable Long id) {
        var a = service.get(id);
        var scanTask = scanTaskRepository.findLatestBySubjectAndType("artifact", id, "full");
        return Result.ok(new ImageArtifactDetailResponse(a.id(), a.buildId(), a.repository(), a.digest(),
                a.sizeBytes(), a.builtAt(), a.sbomJson(), a.scanJson(), a.signature(),
                profileService.find("artifact", id).map(p -> p.scannedAt()).orElse(null),
                scanTask.map(t -> t.status()).orElse("none"),
                scanTask.map(t -> t.finishedAt() != null ? t.finishedAt()
                        : (t.startedAt() != null ? t.startedAt() : t.createdAt())).orElse(null),
                contentScanService.activeTaskId("artifact", id),
                scanTask.filter(t -> "failed".equals(t.status())).map(t -> t.errorMessage()).orElse(null),
                a.tag()));
    }


    @Operation(summary = "镜像特征")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/features")
    public Result<java.util.List<FeatureResponse>> features(@PathVariable Long id) {
        return Result.ok(profileService.features("artifact", id).stream()
                .map(f -> new FeatureResponse(f.key(), f.value(), f.kind(), f.source())).toList());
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
        var profile = profileService.find("artifact", id).orElse(null);
        if (profile == null) {
            return Result.ok(PageResult.of(page, size, 0, java.util.List.of()));
        }
        var res = profileService.components(profile.id(), page, size, keyword);
        return Result.ok(PageResult.of(res.page(), res.size(), res.total(),
                res.records().stream().map(c -> new ImageComponentResponse(c.name(), c.version(), c.type(),
                        c.license(), c.purl(), c.source(), c.ecosystem(), c.category())).toList()));
    }

    private ImageProfileResponse profileResponse(Long id) {
        var profile = profileService.find("artifact", id).orElse(null);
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
        var a = service.get(id);
        return new String[]{a.repository(), a.digest(), null, null};
    }


    @Operation(summary = "产物事件（构建+扫描合流，时间升序）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/events")
    public Result<java.util.List<com.maas.image.adapter.web.dto.ArtifactEventResponse>> events(@PathVariable Long id) {
        return Result.ok(eventService.list(id));
    }

    @Operation(summary = "批量删除产物")
    @RequirePermission(module = "image", action = "delete")
    @PostMapping("/delete-batch")
    public Result<Integer> deleteBatch(@RequestBody java.util.Map<String, java.util.List<Long>> body) {
        return Result.ok(service.deleteBatch(body.get("ids")));
    }

    @Operation(summary = "批量安全扫描")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/content-scan-batch")
    public Result<Integer> contentScanBatch(@RequestBody java.util.Map<String, java.util.List<Long>> body) {
        java.util.List<Long> ids = body.get("ids");
        int n = 0;
        if (ids != null) {
            for (Long id : ids) {
                var a = service.get(id);
                contentScanService.create("artifact", id, com.maas.image.app.support.ImageRefs.repositoryOf(a.repository()), a.digest());
                n++;
            }
        }
        return Result.ok(n);
    }

    @Operation(summary = "结构分析（解析分层/配置/特征）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/inspect")
    public Result<Void> inspect(@PathVariable Long id) {
        var a = service.get(id);
        inspectionService.inspect("artifact", id, com.maas.common.core.tenant.TenantContext.getTenantId(),
                com.maas.image.app.support.ImageRefs.repositoryOf(a.repository()), a.digest(), null, null);
        return Result.ok();
    }

    @Operation(summary = "触发构件/漏洞扫描（builder 执行）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/content-scan")
    public Result<Long> contentScan(@PathVariable Long id) {
        var artifact = service.get(id);
        return Result.ok(contentScanService.create("artifact", id, artifact.repository(), artifact.digest()));
    }

    @Operation(summary = "校验本地仓库可用性")
    @RequirePermission(module = "image", action = "read")
    @PostMapping("/{id}/verify-local")
    public Result<LocalStatusResponse> verifyLocal(@PathVariable Long id) {
        var a = service.get(id);
        var r = probe.probe(a.repository(), a.digest());
        return Result.ok(new LocalStatusResponse(r.available(), r.platforms(), r.publishedAt()));
    }

    @Operation(summary = "删除镜像产物")
    @RequirePermission(module = "image", action = "publish")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok();
    }

    /** 处置结果（M2-a）。 */
    @Operation(summary = "产物处置结果")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/disposition")
    public Result<java.util.Map<String, Object>> disposition(@PathVariable Long id) {
        return Result.ok(dispositionService.artifactDisposition(id));
    }

    /** 豁免阻断（M2-a）。 */
    @Operation(summary = "豁免产物处置阻断")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/waiver")
    public Result<Void> waiver(@PathVariable Long id, @RequestBody(required = false) java.util.Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        dispositionService.waive("artifact", id, reason, "admin");
        return Result.ok(null);
    }

    /** 被阻断且未豁免的产物（治理清单）。 */
    @Operation(summary = "被阻断产物清单")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/dispositions/blocked")
    public Result<java.util.List<java.util.Map<String, Object>>> blocked() {
        return Result.ok(dispositionService.blockedArtifacts());
    }
    /** tag 回滚（M2-d）：创建别名 tag 指向既有 digest。 */
    @Operation(summary = "产物回滚（别名 tag）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/rollback")
    public Result<java.util.Map<String, Object>> rollback(@PathVariable Long id,
                                                          @RequestBody(required = false) java.util.Map<String, String> body) {
        String tag = body == null ? null : body.get("tag");
        return Result.ok(rollbackService.rollback(id, tag));
    }
}
