package com.maas.image.adapter.web;

import com.maas.common.core.result.Result;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.service.BuildTaskService;
import com.maas.image.app.service.ScannerService;
import com.maas.image.app.service.BuilderPresenceService;
import com.maas.image.app.service.ArtifactCleanupService;
import com.maas.image.app.service.DigestRepairService;
import com.maas.image.app.support.InternalTokenVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** 内部接口（builder 上报/拉取）。 */
@Tag(name = "镜像内部接口")
@RestController
@RequestMapping("/internal/images")
public class InternalImageController {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BuildTaskService buildTaskService;
    private final ScannerService contentScanService;
    private final BuilderPresenceService presenceService;
    private final InternalTokenVerifier tokenVerifier;
    private final DigestRepairService digestRepairService;
    private final ArtifactCleanupService artifactCleanupService;

    public InternalImageController(BuildTaskService buildTaskService, ScannerService contentScanService,
                                   BuilderPresenceService presenceService, InternalTokenVerifier tokenVerifier,
                                   DigestRepairService digestRepairService,
                                   ArtifactCleanupService artifactCleanupService) {
        this.buildTaskService = buildTaskService;
        this.contentScanService = contentScanService;
        this.presenceService = presenceService;
        this.tokenVerifier = tokenVerifier;
        this.digestRepairService = digestRepairService;
        this.artifactCleanupService = artifactCleanupService;
    }

    @Operation(summary = "摘要修复（一次性：纠正误用为本地 registry 摘要）")
    @PostMapping("/digest-repair")
    public Result<Object> digestRepair(@RequestParam(defaultValue = "true") boolean dryRun,
                                       @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        return Result.ok(digestRepairService.repair(dryRun));
    }

    @Operation(summary = "拉取待构建任务（HTTP 兜底）")
    @GetMapping("/builds/next")
    public Result<Object> next(@RequestParam(required = false) String nodeId,
                               @RequestParam(required = false) String builder,
                               @RequestParam(required = false) String builderHost,
                               @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        presenceService.touch(nodeId == null ? "http-builder" : nodeId, "http");
        // 原生优先：按 nodeId 查节点目录（vendor/arch/算力唯一事实源）；无在线空闲原生节点时才仿真兜底
        var pendingList = buildTaskService.dispatchableFor(nodeId);
        if (pendingList.isEmpty()) {
            return Result.ok(null);
        }
        var task = pendingList.get(0);
        buildTaskService.markNodeAssigned(task.getId(), nodeId == null ? "http-builder" : nodeId, builder, builderHost);
        return Result.ok(java.util.Map.of("buildId", task.getId(), "spec", buildTaskService.specJson(task.getId())));
    }

    @Operation(summary = "拉取待扫描任务（builder 兜底轮询）")
    @GetMapping("/scans/next")
    public Result<Object> nextInspection(@RequestParam(required = false) String nodeId,
                                         @RequestParam(required = false) String tools,
                                         @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        presenceService.touch(nodeId == null ? "http-builder" : nodeId, "http");
        var task = contentScanService.next(nodeId == null ? "http-builder" : nodeId, tools);
        if (task.isEmpty()) {
            return Result.ok(null);
        }
        var t = task.get();
        return Result.ok(java.util.Map.of("taskId", t.id(), "subjectType", t.subjectType(),
                "subjectId", t.subjectId(), "repository", t.repository(), "reference", t.reference(),
                "scanType", t.scanType() == null ? "full" : t.scanType()));
    }

    @Operation(summary = "扫描任务状态（内部，供 builder 轮询取消）")
    @GetMapping("/scans/{id}/status")
    public Result<Object> inspectionStatus(@PathVariable Long id,
                                           @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        return Result.ok(java.util.Map.of("cancelled", contentScanService.isCancelled(id)));
    }

    @Operation(summary = "上报扫描结果（内部）")
    @PostMapping("/scans/{id}/result")
    public Result<Void> inspectionResult(@PathVariable Long id,
                                         @RequestBody String body,
                                         @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        try {
            JsonNode json = MAPPER.readTree(body);
            String components = json.hasNonNull("components") ? json.get("components").toString() : null;
            String scan = json.hasNonNull("scan") ? json.get("scan").toString() : null;
            contentScanService.submit(id, components, scan, json.path("status").asText("succeeded"),
                    json.path("error").isMissingNode() ? null : json.path("error").asText(null));
        } catch (Exception ex) {  // noqa: BLE001
            contentScanService.submit(id, null, null, "failed", ex.getMessage());
        }
        return Result.ok();
    }

    @Operation(summary = "摄入构建事件（内部）")
    @PostMapping("/builds/{id}/events")
    public Result<Void> events(@PathVariable Long id,
                               @RequestBody String eventJson,
                               @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        buildTaskService.ingestEvent(id, eventJson);
        return Result.ok();
    }
    @Operation(summary = "失效/重复产物清理（维护）")
    @PostMapping("/artifacts/cleanup")
    public Result<Object> cleanup(@RequestParam(defaultValue = "true") boolean dryRun,
                                  @RequestParam(defaultValue = "500") int max,
                                  @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        return Result.ok(artifactCleanupService.cleanup(dryRun, max));
    }
}
