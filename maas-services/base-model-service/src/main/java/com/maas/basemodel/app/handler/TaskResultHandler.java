/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_RESULT：成功则任务 succeeded 且基模置 available；取消则任务 cancelled。
 *
 * <p>分层：app。约定 status 仅 succeeded/cancelled；失败走 TASK_ERROR。</p>
 */
@Component
public class TaskResultHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskResultHandler.class);

    private final ModelPullTaskRepository pullTaskRepository;
    private final BaseModelRepository baseModelRepository;
    private final com.maas.basemodel.app.service.ModelMetadataExtractor metadataExtractor;
    private final com.maas.basemodel.app.support.ModelPullTransitionService transitions;
    private final com.maas.basemodel.app.service.ModelAssetScanService assetScanService;

    public TaskResultHandler(ModelPullTaskRepository pullTaskRepository,
                             BaseModelRepository baseModelRepository,
                             com.maas.basemodel.app.service.ModelMetadataExtractor metadataExtractor,
                             com.maas.basemodel.app.support.ModelPullTransitionService transitions,
                             com.maas.basemodel.app.service.ModelAssetScanService assetScanService) {
        this.pullTaskRepository = pullTaskRepository;
        this.baseModelRepository = baseModelRepository;
        this.metadataExtractor = metadataExtractor;
        this.transitions = transitions;
        this.assetScanService = assetScanService;
    }

    /**
     * 处理任务终态结果。
     *
     * @param taskId  任务 ID 字符串
     * @param payload 结果负载
     */
    public void handle(String taskId, WsPayloads.TaskResult payload) {
        ModelPullTask task = WsTaskSupport.load(pullTaskRepository, taskId);
        if (task == null) {
            log.warn("ignore TASK_RESULT for task {}", taskId);
            return;
        }
        // 仅对「真终态」幂等忽略；PAUSED/FAILED 仍需处理（迟到成功结果对账/取消）
        PullStatus st = task.getStatus();
        if (st == PullStatus.SUCCEEDED || st == PullStatus.CANCELLED || st == PullStatus.ABANDONED) {
            log.warn("ignore TASK_RESULT for task {} (already {})", taskId, st);
            return;
        }
        try {
            if ("cancelled".equals(payload.status())) {
                // 暂停触发的取消结果：PAUSED 时刻的 cancelled 不是真取消，忽略（保留断点）
                if (st == PullStatus.PAUSED) {
                    log.warn("ignore pause-induced TASK_RESULT(cancelled) for task {}", taskId);
                    return;
                }
                // 取消只应由用户主动发起（cancel() 已即时置 CANCELLED 并下发指令）。
                // 此处收到 puller 迟到的 cancelled（用户取消时任务应已是终态被上方早退），
                // 视为「运行时异常停止」→ 置 FAILED（可重试），后台不产生 CANCELLED。
                transitions.transition(task.getId(), PullEvent.FAIL,
                        java.util.Map.of("error_message", "puller stopped unexpectedly",
                                "finished_at", java.time.OffsetDateTime.now()), "system", null);
                log.warn("[HUB TASK RESULT] taskId={} puller reported cancelled -> FAILED (not user cancel)", taskId);
                return;
            }
            if (!"succeeded".equals(payload.status())) {
                transitions.transition(task.getId(), PullEvent.FAIL,
                        java.util.Map.of("error_message", "puller returned status=" + payload.status(),
                                "finished_at", java.time.OffsetDateTime.now()), "system", null);
                log.debug("[HUB TASK RESULT] taskId={} status={} state->failed", taskId, payload.status());
                return;
            }
            succeed(task, payload);
        } catch (com.maas.common.task.lifecycle.IllegalTransitionException ex) {
            // 非法迁移不应导致 500：记录并忽略（成功的对账交由运行时/生命周期正确性保证）
            log.warn("[HUB TASK RESULT] illegal transition task={} status={} from={} err={}",
                    taskId, payload.status(), st, ex.getMessage());
        }
    }

    /** 成功落库：任务 succeeded + 基模 available；dry-run 仅标记任务成功，不动基模存储元数据。 */
    private void succeed(ModelPullTask task, WsPayloads.TaskResult payload) {
        // 合法迁移：暂停中完成 → 先 RESUME(PAUSED→PENDING)；ACK 丢失 → ACCEPT(PENDING→RUNNING)。
        ModelPullTask cur = pullTaskRepository.findById(task.getId()).orElse(task);
        if (cur.getStatus() == PullStatus.PAUSED) {
            cur = transitions.transition(cur.getId(), PullEvent.RESUME, java.util.Map.of(),
                    "system", "completed while paused");
        }
        if (cur.getStatus() == PullStatus.PENDING) {
            transitions.transition(cur.getId(), PullEvent.ACCEPT,
                    java.util.Map.of("started_at", java.time.OffsetDateTime.now()), "system", null);
        }
        java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
        sets.put("output_uri", payload.outputUri());
        sets.put("progress", 100);
        sets.put("finished_at", java.time.OffsetDateTime.now());
        sets.put("error_message", null);
        ModelPullTask done = transitions.transition(task.getId(), PullEvent.COMPLETE, sets, "system", null);
        final Long baseModelId = done.getBaseModelId();
        if (Boolean.TRUE.equals(payload.dryRun())) {
            log.info("[HUB TASK RESULT] taskId={} status=succeeded dryRun=true 跳过基模元数据更新 baseModelId={}",
                    task.getId(), baseModelId);
            return;
        }
        long size = payload.sizeBytes() == null ? 0L : payload.sizeBytes();
        baseModelRepository.findById(baseModelId).ifPresent(model -> {
            model.markAvailable(payload.outputUri(), size, payload.checksum());
            boolean enriched = metadataExtractor.enrich(model);
            baseModelRepository.update(model);
            if (enriched) {
                log.info("[HUB TASK RESULT] auto-extracted model metadata baseModelId={}", baseModelId);
            }
        });
        log.info("[HUB TASK RESULT] taskId={} status=succeeded outputUri={} sizeBytes={} baseModelId={} state=running->succeeded",
                task.getId(), payload.outputUri(), size, baseModelId);
        // 拉取成功后异步触发收尾（Phase 0：创建扫描任务；受 MAAS_MODEL_ASSET_SCAN_ENABLED 控制）
        assetScanService.onPullSucceeded(baseModelId, task.getRevision(), payload.outputUri());
    }
}
