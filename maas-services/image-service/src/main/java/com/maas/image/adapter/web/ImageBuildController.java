package com.maas.image.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.adapter.web.dto.BuildCreateRequest;
import com.maas.image.adapter.web.dto.BuildEventResponse;
import com.maas.image.adapter.web.dto.BuildTaskResponse;
import com.maas.image.app.service.BuildTaskService;
import com.maas.image.adapter.ws.BuilderDispatcher;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.vo.BuildStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** 构建任务接口。 */
@Tag(name = "镜像构建")
@RestController
@RequestMapping("/api/v1/images/builds")
public class ImageBuildController {

    private final BuildTaskService service;
    private final BuilderDispatcher dispatcher;
    private final com.maas.image.app.support.BuildTaskEnricher enricher;

    public ImageBuildController(BuildTaskService service, BuilderDispatcher dispatcher,
                                com.maas.image.app.support.BuildTaskEnricher enricher) {
        this.service = service;
        this.dispatcher = dispatcher;
        this.enricher = enricher;
    }

    @Operation(summary = "分页查询构建任务")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<PageResult<BuildTaskResponse>> page(@RequestParam(required = false) String status,
                                                      @RequestParam(required = false) String group,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) Long from,
                                                      @RequestParam(required = false) Long to,
                                                      @RequestParam(required = false) String sort,
                                                      @RequestParam(defaultValue = "1") long page,
                                                      @RequestParam(defaultValue = "20") long size) {
        java.util.List<BuildStatus> statuses = new java.util.ArrayList<>();
        if ("active".equalsIgnoreCase(group)) {
            statuses.add(BuildStatus.PENDING);
            statuses.add(BuildStatus.QUEUED);
            statuses.add(BuildStatus.RUNNING);
            statuses.add(BuildStatus.CANCELLING);
        } else if (status != null && !status.isBlank()) {
            statuses.add(BuildStatus.fromWire(status));
        }
        java.time.OffsetDateTime fromTs = from == null ? null
                : java.time.OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(from), java.time.ZoneId.systemDefault());
        java.time.OffsetDateTime toTs = to == null ? null
                : java.time.OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(to), java.time.ZoneId.systemDefault());
        PageResult<BuildTask> result = service.page(statuses, keyword, fromTs, toTs, sort, page, size);
        var extras = enricher.enrich(result.records());
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream().map(t -> toResponse(t, extras)).toList()));
    }

    @Operation(summary = "构建任务各状态计数")    @RequirePermission(module = "image", action = "read")
    @GetMapping("/status-counts")
    public Result<java.util.Map<String, Long>> statusCounts() {
        return Result.ok(service.statusCounts());
    }

    @Operation(summary = "批量取消构建任务（仅非终态）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/cancel-batch")
    public Result<java.util.List<java.util.Map<String, Object>>> cancelBatch(@RequestBody java.util.Map<String, java.util.List<Long>> body) {
        return Result.ok(service.cancelBatch(body.get("ids")));
    }

    @Operation(summary = "提交构建")
    @RequirePermission(module = "image", action = "create")
    @PostMapping
    public Result<BuildTaskResponse> create(@RequestBody BuildCreateRequest request) {
        BuildTask task = service.create(request.specId(), request.specJson(), request.nodeId(),
                request.source(), request.actor(), Boolean.TRUE.equals(request.force()));
        if (!"waiting_for_dependency".equals(task.getReason())) {
            dispatcher.dispatch(task);
        }
        return Result.ok(toResponse(task));
    }

    @Operation(summary = "复活构建任务（ABANDONED→PENDING）")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/revive")
    public Result<BuildTaskResponse> revive(@PathVariable Long id) {
        return Result.ok(toResponse(service.revive(id)));
    }

    @Operation(summary = "构建状态机定义（states + transitions）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/state-machine")
    public Result<java.util.Map<String, Object>> stateMachine() {
        return Result.ok(service.stateMachine());
    }

    @Operation(summary = "构建产物（最近一条）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/artifact")
    public Result<Object> artifact(@PathVariable Long id) {
        var a = service.artifact(id);
        if (a == null) {
            return Result.ok(null);
        }
        java.util.List<String> platforms = new java.util.ArrayList<>();
        if (a.platformsJson() != null && !a.platformsJson().isBlank()) {
            try {
                var arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree(a.platformsJson());
                arr.forEach(n -> platforms.add(n.asText()));
            } catch (Exception ignored) {  // noqa: BLE001
                // 忽略解析失败
            }
        }
        return Result.ok(java.util.Map.of("artifactId", a.id(), "repository", a.repository() == null ? "" : a.repository(),
                "tag", a.tag() == null ? "" : a.tag(),
                "digest", a.digest() == null ? "" : a.digest(), "sizeBytes", a.sizeBytes() == null ? 0L : a.sizeBytes(),
                "platforms", platforms));
    }

    @Operation(summary = "构建规约快照")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/spec")
    public Result<java.util.Map<String, Object>> spec(@PathVariable Long id) {
        return Result.ok(java.util.Map.of("specJson", service.specJson(id) == null ? "" : service.specJson(id)));
    }

    @Operation(summary = "生成的 Dockerfile")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/dockerfile")
    public Result<java.util.Map<String, Object>> dockerfile(@PathVariable Long id) {
        return Result.ok(java.util.Map.of("dockerfile", service.dockerfile(id) == null ? "" : service.dockerfile(id)));
    }

    @Operation(summary = "构建依赖视图")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/dependencies")
    public Result<com.maas.image.adapter.web.dto.BuildDependencyResponse> dependencies(@PathVariable Long id) {
        var d = service.dependency(id);
        return Result.ok(new com.maas.image.adapter.web.dto.BuildDependencyResponse(
                d.baseImage(), d.repository(), d.digests(), d.producerId(), d.producerStatus()));
    }

    @Operation(summary = "规约对比（上次成功）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/spec-diff")
    public Result<com.maas.image.adapter.web.dto.BuildSpecDiffResponse> specDiff(@PathVariable Long id) {
        var d = service.specDiff(id);
        return Result.ok(new com.maas.image.adapter.web.dto.BuildSpecDiffResponse(
                d.previousId(), d.previousSpecJson(), d.currentSpecJson()));
    }

    @Operation(summary = "构建任务详情")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}")
    public Result<BuildTaskResponse> get(@PathVariable Long id) {
        return Result.ok(toResponse(service.get(id)));
    }

    @Operation(summary = "取消构建")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/cancel")
    public Result<BuildTaskResponse> cancel(@PathVariable Long id) {
        return Result.ok(toResponse(service.cancel(id)));
    }

    @Operation(summary = "重试构建")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/retry")
    public Result<BuildTaskResponse> retry(@PathVariable Long id) {
        return Result.ok(toResponse(service.retry(id)));
    }

    @Operation(summary = "构建事件分页")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/events")
    public Result<PageResult<BuildEventResponse>> events(@PathVariable Long id,
                                                         @RequestParam(defaultValue = "1") long page,
                                                         @RequestParam(defaultValue = "200") long size) {
        var result = service.events(id, page, size);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream()
                        .map(ImageBuildController::toEventResponse)
                        .toList()));
    }

    @Operation(summary = "构建事件游标查询（sequence 递增）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/events/cursor")
    public Result<java.util.List<BuildEventResponse>> eventsCursor(@PathVariable Long id,
                                                                   @RequestParam(defaultValue = "0") long after,
                                                                   @RequestParam(defaultValue = "200") int limit) {
        return Result.ok(service.eventsAfter(id, after, limit).stream()
                .map(ImageBuildController::toEventResponse).toList());
    }

    private static BuildEventResponse toEventResponse(com.maas.image.domain.vo.BuildEventView e) {
        return new BuildEventResponse(e.id(), e.buildId(), e.type(), e.payload(), e.createdAt(),
                e.fromState(), e.toState(), e.event(), e.operator(), e.sequenceNumber());
    }

    private BuildTaskResponse toResponse(BuildTask t) {
        var e = enricher.enrich(t);
        return BuildTaskAssembler.toResponse(t, e.specName(), e.baseImage(), e.baseImageId());
    }

    private BuildTaskResponse toResponse(BuildTask t, java.util.Map<Long, com.maas.image.app.support.BuildTaskEnricher.Extra> extras) {
        var e = extras.getOrDefault(t.getId(), new com.maas.image.app.support.BuildTaskEnricher.Extra(null, null, null));
        return BuildTaskAssembler.toResponse(t, e.specName(), e.baseImage(), e.baseImageId());
    }
}
