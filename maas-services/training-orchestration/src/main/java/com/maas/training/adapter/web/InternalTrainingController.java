/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.training.adapter.web.dto.JobEventRequest;
import com.maas.training.adapter.web.dto.NodeOfflineRequest;
import com.maas.training.app.service.JobEventIngestService;
import com.maas.training.app.support.InternalTokenVerifier;
import com.maas.training.app.support.HeartbeatPolicy;
import com.maas.training.app.service.TrainingJobCommandService;
import com.maas.training.app.service.TrainingPrometheusMetricsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 训练内部接口（集群内，供 scheduler 手动释放转发）。
 *
 * <p>分层：adapter/web。网关不路由 /internal/**，由调度服务直连调用。</p>
 */
@Tag(name = "训练内部接口", description = "供 scheduler 暂停训练以释放显存（M2）")
@RestController
@RequestMapping("/internal/training-jobs")
public class InternalTrainingController {

    private final TrainingJobCommandService commandService;
    private final JobEventIngestService jobEventIngestService;
    private final TrainingPrometheusMetricsService metricsService;
    private final InternalTokenVerifier tokenVerifier;
    private final HeartbeatPolicy heartbeatPolicy;
    private final com.maas.training.domain.repository.TrainingJobRepository jobRepository;
    private final com.maas.training.app.service.EngineJobService engineJobService;
    private final long retryBaseSeconds;
    private final long retryMaxSeconds;

    public InternalTrainingController(TrainingJobCommandService commandService,
                                      JobEventIngestService jobEventIngestService,
                                      TrainingPrometheusMetricsService metricsService,
                                      InternalTokenVerifier tokenVerifier,
                                      HeartbeatPolicy heartbeatPolicy,
                                      com.maas.training.domain.repository.TrainingJobRepository jobRepository,
                                      com.maas.training.app.service.EngineJobService engineJobService,
                                      @org.springframework.beans.factory.annotation.Value("${maas.training.retry.base-seconds:30}") long retryBaseSeconds,
                                      @org.springframework.beans.factory.annotation.Value("${maas.training.retry.max-seconds:600}") long retryMaxSeconds) {
        this.commandService = commandService;
        this.jobEventIngestService = jobEventIngestService;
        this.metricsService = metricsService;
        this.tokenVerifier = tokenVerifier;
        this.heartbeatPolicy = heartbeatPolicy;
        this.jobRepository = jobRepository;
        this.engineJobService = engineJobService;
        this.retryBaseSeconds = Math.max(5, retryBaseSeconds);
        this.retryMaxSeconds = Math.max(this.retryBaseSeconds, retryMaxSeconds);
    }

    /**
     * Prometheus 指标（聚合；开放抓取，不需内部 token）。
     *
     * @return Prometheus 文本
     */
    @Operation(summary = "训练指标（Prometheus，内部）")
    @GetMapping(value = "/metrics", produces = "text/plain;version=0.0.4;charset=utf-8")
    public String metrics() {
        return metricsService.render();
    }

    /**
     * 摄入作业事件（node-agent 解析 stdout JSON Lines 后上报，P3）。
     *
     * @param id    任务 ID
     * @param event 作业事件
     * @return 空结果
     */
    @Operation(summary = "摄入作业事件（内部）")
    @PostMapping("/{id}/job-events")
    public Result<Void> jobEvents(@PathVariable Long id, @RequestBody JobEventRequest event,
                                 @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        jobEventIngestService.ingest(String.valueOf(id), event);
        return Result.ok();
    }

    /**
     * 批量摄入作业事件（node-agent 批量上报，F6）。
     *
     * @param id     任务 ID
     * @param events 事件列表
     * @param token  内部令牌
     * @return 空结果
     */
    @Operation(summary = "批量摄入作业事件（内部）")
    @PostMapping("/{id}/job-events/batch")
    public Result<Void> jobEventsBatch(@PathVariable Long id,
                                       @RequestBody java.util.List<JobEventRequest> events,
                                       @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        jobEventIngestService.ingestAll(String.valueOf(id), events);
        return Result.ok();
    }

    /**
     * 暂停训练任务（优雅停止并释放显存，保留 paused 状态与检查点）。
     *
     * @param id 任务 ID
     * @return 空结果
     */
    @Operation(summary = "查看生效的静默超时/退避策略（内部，只读）")
    @GetMapping("/heartbeat-policy")
    public Result<java.util.Map<String, Object>> heartbeatPolicy(
            @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        return Result.ok(java.util.Map.of(
                "heartbeatDefaultSeconds", heartbeatPolicy.getDefaultSeconds(),
                "heartbeatMinSeconds", heartbeatPolicy.getMinSeconds(),
                "heartbeatMaxSeconds", heartbeatPolicy.getMaxSeconds(),
                "phases", heartbeatPolicy.effectivePhases(),
                "retryBaseSeconds", retryBaseSeconds,
                "retryMaxSeconds", retryMaxSeconds));
    }

    @Operation(summary = "引擎作业信息上报（内部）", description = "node-agent 上报作业容器详情，控制面落库供查询")
    @PostMapping("/{id}/engine-info")
    public Result<Void> engineInfo(@PathVariable String id,
                                   @RequestBody java.util.Map<String, Object> body,
                                   @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        Long jobId = null;
        try {
            jobId = Long.valueOf(id);
        } catch (NumberFormatException ignored) {
            // 非数值则仅按引擎作业 ID 落库
        }
        engineJobService.upsert(
                String.valueOf(body.getOrDefault("engineJobId", "")),
                jobId,
                body.get("nodeId") == null ? null : String.valueOf(body.get("nodeId")),
                body.get("image") == null ? null : String.valueOf(body.get("image")),
                body.get("containerId") == null ? null : String.valueOf(body.get("containerId")),
                body.get("status") == null ? null : String.valueOf(body.get("status")),
                body.get("exitCode") instanceof Number n ? n.intValue() : null);
        return Result.ok();
    }

    @Operation(summary = "活跃作业 ID（内部）", description = "返回 running/paused/cancelling 的作业 ID，供节点回收孤儿容器")
    @GetMapping("/active-ids")
    public Result<java.util.List<String>> activeIds(
            @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        return Result.ok(jobRepository.listActiveIds().stream().map(String::valueOf).toList());
    }

    @Operation(summary = "节点离线通知（内部）", description = "将该节点在途 RUNNING 任务置 failed（P4）")
    @PostMapping("/node-offline")
    public Result<Integer> nodeOffline(@RequestBody NodeOfflineRequest request,
                                       @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        tokenVerifier.verify(token);
        return Result.ok(commandService.onNodeOffline(request.nodeId()));
    }

    @Operation(summary = "暂停训练任务（内部）")
    @PostMapping("/{id}/pause")
    public Result<Void> pause(@PathVariable Long id) {
        commandService.pause(id);
        return Result.ok();
    }
}
