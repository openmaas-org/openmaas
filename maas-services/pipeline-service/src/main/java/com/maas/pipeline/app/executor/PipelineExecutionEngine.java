/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.domain.repository.PipelineStageRepository;
import com.maas.pipeline.domain.vo.PipelineEventType;
import com.maas.pipeline.domain.vo.PipelineStageStatus;
import com.maas.pipeline.app.service.PipelineEventService;
import com.maas.pipeline.app.service.PipelineCostService;
import com.maas.pipeline.app.service.PipelineLogService;
import com.maas.pipeline.infrastructure.rpc.PipelineNotificationClient;
import com.maas.pipeline.app.support.PipelineMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * 流水线阶段执行引擎。
 *
 * <p>分层：app/executor。按顺序推进阶段；失败保留现场，取消在阶段边界生效。</p>
 */
@Component
public class PipelineExecutionEngine {

    private static final Logger log = LoggerFactory.getLogger(PipelineExecutionEngine.class);

    private final PipelineRunRepository runRepository;
    private final PipelineStageRepository stageRepository;
    private final PipelineEventService eventService;
    private final PipelineLogService logService;
    private final PipelineNotificationClient notificationClient;
    private final PipelineCostService costService;
    private final PipelineMetrics metrics;
    private final Map<com.maas.pipeline.domain.vo.PipelineStageKey, PipelineStageHandler> handlers =
            new EnumMap<>(com.maas.pipeline.domain.vo.PipelineStageKey.class);

    public PipelineExecutionEngine(PipelineRunRepository runRepository,
                                   PipelineStageRepository stageRepository,
                                   PipelineEventService eventService,
                                   PipelineLogService logService,
                                   PipelineNotificationClient notificationClient,
                                   PipelineCostService costService,
                                   PipelineMetrics metrics,
                                   List<PipelineStageHandler> stageHandlers) {
        this.runRepository = runRepository;
        this.stageRepository = stageRepository;
        this.eventService = eventService;
        this.logService = logService;
        this.notificationClient = notificationClient;
        this.costService = costService;
        this.metrics = metrics;
        for (PipelineStageHandler handler : stageHandlers) {
            handlers.put(handler.stageKey(), handler);
        }
    }

    /**
     * 推进运行到终态或失败。
     *
     * @param run 已领取运行
     * @param leaseValid 租约是否仍有效
     */
    public void execute(PipelineRun run, BooleanSupplier leaseValid) {
        List<PipelineStage> stages = stageRepository.listByRunId(run.getRunId());
        for (PipelineStage stage : stages) {
            if (stage.getStatus() == PipelineStageStatus.SUCCEEDED
                    || stage.getStatus() == PipelineStageStatus.SKIPPED) {
                continue;
            }
            if (!leaseValid.getAsBoolean()) {
                log.warn("[PIPELINE] lease lost run={} stage={}", run.getRunId(), stage.getStageKey());
                return;
            }
            PipelineRun latestRun = runRepository.findByRunId(run.getRunId()).orElse(run);
            if (latestRun.isCancelRequested()
                    || latestRun.getStatus() == com.maas.pipeline.domain.vo.PipelineRunStatus.CANCELLED) {
                cancelRemaining(latestRun, stages, stage);
                return;
            }
            PipelineStageHandler handler = handlers.get(stage.getStageKey());
            if (handler == null) {
                fail(run, stage, "STAGE_HANDLER_MISSING", "未注册阶段处理器: " + stage.getStageKey());
                return;
            }
            stage.start();
            stageRepository.update(stage);
            run.setCurrentStage(stage.getStageKey().wire());
            runRepository.update(run);
            logService.append(run.getRunId(), stage.getStageKey().wire(),
                    "stage " + stage.getStageKey().wire() + " started");
            eventService.append(run.getRunId(), stage.getStageKey().wire(),
                    PipelineEventType.STAGE_STARTED, Map.of("attempt", stage.getAttempt()), "executor");
            try {
                PipelineStageHandler.StageResult result = handler.execute(run, stage);
                PipelineRun fresh = runRepository.findByRunId(run.getRunId()).orElse(run);
                if (fresh.getStatus() == com.maas.pipeline.domain.vo.PipelineRunStatus.CANCELLED) {
                    log.info("[PIPELINE] run={} cancelled while stage={} finished", run.getRunId(), stage.getStageKey());
                    return;
                }
                stage.succeed(result.sourceType(), result.sourceId(), result.reused(), result.metricsJson());
                stageRepository.update(stage);
                runRepository.update(run);
                logService.append(run.getRunId(), stage.getStageKey().wire(),
                        "stage " + stage.getStageKey().wire() + " succeeded reused=" + result.reused());
                eventService.append(run.getRunId(), stage.getStageKey().wire(),
                        PipelineEventType.STAGE_SUCCEEDED,
                        Map.of("sourceType", result.sourceType() == null ? "" : result.sourceType(),
                                "sourceId", result.sourceId() == null ? 0 : result.sourceId(),
                                "reused", result.reused()), "executor");
                log.info("[PIPELINE] stage={} run={} status=SUCCEEDED reused={}",
                        stage.getStageKey(), run.getRunId(), result.reused());
            } catch (Exception ex) {  // noqa: BLE001 - 阶段失败保留现场
                fail(run, stage, "STAGE_FAILED", ex.getMessage());
                return;
            }
        }
        run.setCurrentStage(null);
        run.markSucceeded();
        costService.applyActual(run);
        runRepository.update(run);
        logService.append(run.getRunId(), null, "run succeeded");
        eventService.append(run.getRunId(), null, PipelineEventType.RUN_SUCCEEDED, Map.of(), "executor");
        notificationClient.terminal(run, "SUCCEEDED");
        metrics.terminal("SUCCEEDED");
        log.info("[PIPELINE] run={} status=SUCCEEDED", run.getRunId());
    }

    /**
     * 取消运行（可由取消协调器调用）。
     *
     * @param run 运行
     */
    public void cancel(PipelineRun run) {
        List<PipelineStage> stages = stageRepository.listByRunId(run.getRunId());
        PipelineStage current = stages.stream()
                .filter(stage -> stage.getStageKey().wire().equals(run.getCurrentStage()))
                .findFirst()
                .orElse(stages.stream().filter(stage -> stage.getStatus() == PipelineStageStatus.RUNNING)
                        .findFirst().orElse(null));
        if (current != null) {
            cancelRemaining(run, stages, current);
        } else {
            run.markCancelled();
            runRepository.update(run);
        }
    }

    private void cancelRemaining(PipelineRun run, List<PipelineStage> stages, PipelineStage current) {
        PipelineStageHandler handler = handlers.get(current.getStageKey());
        if (handler != null) {
            try {
                handler.cancel(run, current);
            } catch (Exception ex) {  // noqa: BLE001 - 取消失败不阻断状态
                log.warn("[PIPELINE] cancel handler failed run={} stage={}: {}",
                        run.getRunId(), current.getStageKey(), ex.getMessage());
            }
        }
        for (PipelineStage stage : stages) {
            if (!stage.getStatus().isTerminal()) {
                stage.cancel();
                stageRepository.update(stage);
            }
        }
        run.markCancelled();
        costService.applyActual(run);
        runRepository.update(run);
        logService.append(run.getRunId(), current.getStageKey().wire(), "run cancelled");
        eventService.append(run.getRunId(), current.getStageKey().wire(),
                PipelineEventType.RUN_CANCELLED, Map.of(), "executor");
        notificationClient.terminal(run, "CANCELLED");
        metrics.terminal("CANCELLED");
        log.info("[PIPELINE] run={} status=CANCELLED", run.getRunId());
    }

    private void fail(PipelineRun run, PipelineStage stage, String code, String message) {
        stage.fail(code, message);
        stageRepository.update(stage);
        run.markFailed(code, message);
        costService.applyActual(run);
        runRepository.update(run);
        logService.append(run.getRunId(), stage.getStageKey().wire(),
                "stage " + stage.getStageKey().wire() + " failed: " + message);
        eventService.append(run.getRunId(), stage.getStageKey().wire(),
                PipelineEventType.STAGE_FAILED, Map.of("code", code, "message", message == null ? "" : message),
                "executor");
        eventService.append(run.getRunId(), null, PipelineEventType.RUN_FAILED,
                Map.of("code", code, "message", message == null ? "" : message), "executor");
        notificationClient.terminal(run, "FAILED");
        metrics.terminal("FAILED");
        metrics.stageFailed(stage.getStageKey().wire());
        log.warn("[PIPELINE] run={} stage={} status=FAILED error={}",
                run.getRunId(), stage.getStageKey(), message);
    }
}
