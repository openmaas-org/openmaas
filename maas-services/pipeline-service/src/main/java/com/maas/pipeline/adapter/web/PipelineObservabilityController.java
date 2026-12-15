/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.pipeline.adapter.web.dto.PipelineEventResponse;
import com.maas.pipeline.adapter.web.dto.PipelineLogResponse;
import com.maas.pipeline.adapter.web.dto.PipelineRunResponse;
import com.maas.pipeline.adapter.web.dto.PipelineStageResponse;
import com.maas.pipeline.app.service.PipelineEventService;
import com.maas.pipeline.app.service.PipelineLogService;
import com.maas.pipeline.app.service.PipelineRunService;
import com.maas.pipeline.app.service.PipelineLogArchiveService;
import com.maas.pipeline.domain.entity.PipelineRunLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 流水线可观测接口：阶段、事件、日志与 SSE。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "AI 训推流水线-观测", description = "阶段、事件、日志与 SSE")
@RestController
@RequestMapping("/api/v1/pipeline/runs")
@RequirePermission(module = "pipeline", action = "read")
public class PipelineObservabilityController {

    private final PipelineRunService runService;
    private final PipelineEventService eventService;
    private final PipelineLogService logService;
    private final PipelineLogArchiveService archiveService;
    private final ObjectMapper objectMapper;
    private final ScheduledExecutorService streamPool =
            Executors.newScheduledThreadPool(2, r -> {
                Thread thread = new Thread(r, "pipeline-log-stream");
                thread.setDaemon(true);
                return thread;
            });

    public PipelineObservabilityController(PipelineRunService runService,
                                           PipelineEventService eventService,
                                           PipelineLogService logService,
                                           PipelineLogArchiveService archiveService,
                                           ObjectMapper objectMapper) {
        this.runService = runService;
        this.eventService = eventService;
        this.logService = logService;
        this.archiveService = archiveService;
        this.objectMapper = objectMapper;
    }

    /** 查询运行资源视图。 */
    @Operation(summary = "查询流水线运行资源")
    @GetMapping("/{runId}/resources")
    public Result<Map<String, Object>> resources(@PathVariable String runId) {
        return Result.ok(runService.resources(runId));
    }

    /** 查询阶段。 */
    @Operation(summary = "查询流水线阶段")
    @GetMapping("/{runId}/stages")
    public Result<List<PipelineStageResponse>> stages(@PathVariable String runId) {
        PipelineRunResponse run = runService.detail(runId);
        return Result.ok(run.stages() == null ? List.of() : run.stages());
    }

    /** 查询事件。 */
    @Operation(summary = "查询流水线事件")
    @GetMapping("/{runId}/events")
    public Result<List<PipelineEventResponse>> events(@PathVariable String runId,
                                                      @RequestParam(defaultValue = "0") long after,
                                                      @RequestParam(defaultValue = "200") int limit) {
        List<PipelineEventResponse> rows = eventService.listAfter(runId, after, limit).stream()
                .map(e -> new PipelineEventResponse(e.getSeq(), e.getStageKey(),
                        e.getType() == null ? null : e.getType().name(), e.getPayloadJson(),
                        e.getActor(), e.getCreatedAt()))
                .toList();
        return Result.ok(rows);
    }

    /** 查询日志。 */
    @Operation(summary = "查询流水线日志")
    @GetMapping("/{runId}/logs")
    public Result<List<PipelineLogResponse>> logs(@PathVariable String runId,
                                                  @RequestParam(required = false) String stageKey,
                                                  @RequestParam(defaultValue = "0") long after,
                                                  @RequestParam(defaultValue = "500") int limit) {
        List<PipelineLogResponse> rows = logService.listAfter(runId, stageKey, after, limit).stream()
                .map(l -> new PipelineLogResponse(l.getSeq(), l.getStageKey(), l.getLine(), l.getCreatedAt()))
                .toList();
        return Result.ok(rows);
    }

    /** 恢复归档日志。 */
    @Operation(summary = "恢复流水线归档日志")
    @RequirePermission(module = "pipeline", action = "update")
    @PostMapping("/{runId}/logs/restore")
    public Result<Map<String, Object>> restoreLogs(@PathVariable String runId) {
        return Result.ok(Map.of("restored", archiveService.restore(runId)));
    }

    /** 日志检索。 */
    @Operation(summary = "检索流水线日志")
    @GetMapping("/{runId}/logs/search")
    public Result<List<PipelineLogResponse>> search(@PathVariable String runId,
                                                    @RequestParam String q,
                                                    @RequestParam(defaultValue = "200") int limit) {
        List<PipelineLogResponse> rows = logService.search(runId, q, limit).stream()
                .map(l -> new PipelineLogResponse(l.getSeq(), l.getStageKey(), l.getLine(), l.getCreatedAt()))
                .toList();
        return Result.ok(rows);
    }

    /** 日志 SSE。 */
    @Operation(summary = "流式读取流水线日志")
    @GetMapping(value = "/{runId}/logs/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter logStream(@PathVariable String runId,
                                @RequestParam(required = false) String stageKey,
                                @RequestParam(defaultValue = "0") long after) {
        SseEmitter emitter = new SseEmitter(0L);
        AtomicLong cursor = new AtomicLong(Math.max(0, after));
        AtomicLong lastBeat = new AtomicLong(System.currentTimeMillis());
        ScheduledFuture<?> future = streamPool.scheduleWithFixedDelay(() -> {
            try {
                List<PipelineRunLog> rows = logService.listAfter(runId, stageKey, cursor.get(), 100);
                if (rows.isEmpty()) {
                    long now = System.currentTimeMillis();
                    if (now - lastBeat.get() >= 15000) {
                        emitter.send(SseEmitter.event().comment("keepalive"));
                        lastBeat.set(now);
                    }
                    return;
                }
                for (PipelineRunLog row : rows) {
                    cursor.set(row.getSeq());
                    PipelineLogResponse payload = new PipelineLogResponse(
                            row.getSeq(), row.getStageKey(), row.getLine(), row.getCreatedAt());
                    emitter.send(SseEmitter.event().name("log")
                            .id(String.valueOf(row.getSeq()))
                            .data(objectMapper.writeValueAsString(payload)));
                }
            } catch (IOException ex) {
                emitter.completeWithError(ex);
                throw new IllegalStateException(ex);
            } catch (Exception ex) {  // noqa: BLE001
                emitter.completeWithError(ex);
                throw new IllegalStateException(ex);
            }
        }, 0, 1, TimeUnit.SECONDS);
        emitter.onCompletion(() -> future.cancel(false));
        emitter.onTimeout(() -> future.cancel(false));
        emitter.onError(ex -> future.cancel(false));
        return emitter;
    }
}
