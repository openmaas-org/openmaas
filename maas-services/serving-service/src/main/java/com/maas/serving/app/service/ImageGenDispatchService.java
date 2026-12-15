/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.port.ImageGenCommandPort;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import com.maas.serving.domain.vo.ImageGenStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 图像生成任务调度：选择 worker → 条件领取 → 下发 TASK_ASSIGN。
 *
 * <p>分层：app/service。worker 单任务串行，由 catalog 预留槽位；下发失败退回 queued。</p>
 */
@Service
public class ImageGenDispatchService {

    private static final Logger log = LoggerFactory.getLogger(ImageGenDispatchService.class);

    private final ImageGenTaskService taskService;
    private final ImageGenWorkerCatalog workerCatalog;
    private final ImageGenCommandPort commandPort;

    public ImageGenDispatchService(ImageGenTaskService taskService,
                                   ImageGenWorkerCatalog workerCatalog,
                                   ImageGenCommandPort commandPort) {
        this.taskService = taskService;
        this.workerCatalog = workerCatalog;
        this.commandPort = commandPort;
    }

    /** 扫描 queued 任务并派发；无可用 worker 时保留队列。 */
    public void dispatch() {
        for (ImageGenTask task : taskService.queuedTasks(50)) {
            if (task.getBaseModelUri() == null || task.getBaseModelUri().isBlank()) {
                taskService.failQueued(task.getId(), "MODEL_URI_MISSING",
                        "任务缺少 baseModelUri，无法派发");
                continue;
            }
            boolean needsLora = task.getAdapterDigest() != null;
            boolean needsCondition = taskService.hasCondition(task.getId());
            if (workerCatalog.hasOnlineWorkers(task.getTenantId())
                    && !workerCatalog.hasCompatibleWorker(
                            task.getTenantId(), task.getWidth(), task.getHeight(),
                            needsLora, task.getScheduler(), needsCondition)) {
                int maxResolution = workerCatalog.list(task.getTenantId()).stream()
                        .mapToInt(ImageGenWorkerCatalog.Slot::maxResolution)
                        .max().orElse(0);
                String message = "在线 imagegen-worker 不支持该任务参数：尺寸 "
                        + task.getWidth() + "x" + task.getHeight()
                        + "，最大边长 " + maxResolution
                        + "，LoRA=" + needsLora
                        + "，条件图=" + needsCondition
                        + "，采样器=" + task.getScheduler();
                taskService.failQueued(task.getId(), "NO_CAPABLE_WORKER", message);
                log.warn("[IMAGEGEN DISPATCH] no capable worker taskId={} size={}x{} max={} "
                                + "lora={} condition={} scheduler={}",
                        task.getId(), task.getWidth(), task.getHeight(), maxResolution,
                        needsLora, needsCondition, task.getScheduler());
                continue;
            }
            Optional<ImageGenWorkerCatalog.Worker> worker = workerCatalog.acquire(
                    task.getTenantId(), task.getWidth(), task.getHeight(),
                    needsLora, task.getScheduler(), needsCondition, task.getBaseDigest());
            if (worker.isEmpty()) {
                log.debug("[IMAGEGEN DISPATCH] no free worker taskId={} online={}",
                        task.getId(), workerCatalog.hasOnlineWorkers(task.getTenantId()));
                continue;
            }
            ImageGenWorkerCatalog.Worker selected = worker.get();
            Optional<ImageGenTask> leased = selected.bootId() == null
                    ? taskService.leaseTask(task.getId(), selected.nodeId())
                    : taskService.leaseTask(task.getId(), selected.nodeId(), selected.bootId());
            if (leased.isEmpty()) {
                workerCatalog.release(selected.nodeId());
                continue;
            }
            try {
                commandPort.assign(leased.get());
            } catch (Exception ex) {  // noqa: BLE001 - 网络/会话失败退回队列
                log.warn("[IMAGEGEN DISPATCH] assign failed taskId={} nodeId={}: {}",
                        task.getId(), selected.nodeId(), ex.getMessage());
                taskService.requeueLease(task.getId(), selected.nodeId());
                workerCatalog.release(selected.nodeId());
            }
        }
    }

    /** 取消运行中的任务：向已绑定 worker 下发 TASK_CANCEL。 */
    public void cancelIfActive(ImageGenTask task) {
        if (task.getWorkerId() == null || task.getWorkerId().isBlank()) {
            return;
        }
        ImageGenStatus status = task.getStatus();
        if (status != ImageGenStatus.LEASED && status != ImageGenStatus.LOADING
                && status != ImageGenStatus.RUNNING && status != ImageGenStatus.POSTPROCESSING) {
            return;
        }
        try {
            commandPort.cancel(task, "user");
        } catch (Exception ex) {  // noqa: BLE001 - 取消下发失败由 reaper 兜底
            log.warn("[IMAGEGEN DISPATCH] cancel failed taskId={} nodeId={}: {}",
                    task.getId(), task.getWorkerId(), ex.getMessage());
        }
    }
}
