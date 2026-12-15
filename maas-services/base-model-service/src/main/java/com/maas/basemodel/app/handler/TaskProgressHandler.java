/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_PROGRESS：按协议约定回填进度。
 *
 * <p>分层：app。字节取 {@code metrics.downloadedBytes/totalBytes}，文件数取
 * {@code step/totalSteps}（缺失时回落 metrics.completedFiles/totalFiles）。</p>
 */
@Component
public class TaskProgressHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskProgressHandler.class);

    private final ModelPullTaskRepository pullTaskRepository;
    private final com.maas.basemodel.app.support.PullTaskEventPublisher eventPublisher;
    private final com.maas.basemodel.app.support.ModelPullTransitionService transitions;

    public TaskProgressHandler(ModelPullTaskRepository pullTaskRepository,
                               com.maas.basemodel.app.support.PullTaskEventPublisher eventPublisher,
                               com.maas.basemodel.app.support.ModelPullTransitionService transitions) {
        this.pullTaskRepository = pullTaskRepository;
        this.eventPublisher = eventPublisher;
        this.transitions = transitions;
    }

    /**
     * 处理进度上报（节流由 puller 侧保证）。
     *
     * @param taskId  任务 ID 字符串
     * @param payload 进度负载
     */
    public void handle(String taskId, WsPayloads.TaskProgress payload) {
        ModelPullTask task = WsTaskSupport.load(pullTaskRepository, taskId);
        if (task == null || task.isTerminal() || task.getStatus() == PullStatus.PAUSED) {
            return;
        }
        // 自愈：收到进度但状态仍为 pending（ACK 丢失/重启）→ 置 running
        if (task.getStatus() == PullStatus.PENDING) {
            java.util.Map<String, Object> sets = new java.util.HashMap<>();
            sets.put("started_at", java.time.OffsetDateTime.now());
            sets.put("error_message", null);
            transitions.transition(task.getId(), com.maas.basemodel.domain.vo.PullEvent.ACCEPT, sets,
                    "system", "auto accept on progress");
            task = WsTaskSupport.load(pullTaskRepository, taskId);
            if (task == null) {
                return;
            }
        }
        JsonNode metrics = payload.metrics();
        Long downloaded = longValue(metrics, "downloadedBytes");
        Long total = longValue(metrics, "totalBytes");
        // 钳制：下载量不超过总量（避免累计超量/百分比越界）
        if (downloaded != null && total != null && total > 0 && downloaded > total) {
            downloaded = total;
        }
        Long reused = longValue(metrics, "reusedBytes");
        Integer completed = intValue(payload.step(), metrics, "completedFiles");
        Integer totalFiles = intValue(payload.totalSteps(), metrics, "totalFiles");
        task.updateProgress(downloaded, total, completed, totalFiles);
        if (reused != null) {
            long prevReused = task.getReusedBytes() == null ? 0L : task.getReusedBytes();
            if (reused > prevReused) {
                task.setReusedBytes(reused);   // 复用字节单调取大
            }
        }
        if (downloaded == null) {
            // 无字节明细时至少保留 puller 上报的百分比
            task.setProgress(payload.progress());
        }
        pullTaskRepository.update(task);
        eventPublisher.publish(task, longValue(metrics, "speedBps"), longValue(metrics, "sampledAt"));
        log.debug("[HUB TASK PROGRESS] taskId={} phase={} progress={} downloadedBytes={} completedFiles={}/{}",
                taskId, payload.phase(), payload.progress(), downloaded, completed, totalFiles);
    }

    /** 读取 metrics 中 long 字段，缺失返回 null。 */
    private Long longValue(JsonNode metrics, String field) {
        if (metrics == null || !metrics.hasNonNull(field)) {
            return null;
        }
        return metrics.path(field).asLong();
    }

    /** 优先取 step/totalSteps，缺失回落 metrics。 */
    private Integer intValue(Long primary, JsonNode metrics, String fallbackField) {
        if (primary != null) {
            return primary.intValue();
        }
        if (metrics == null || !metrics.hasNonNull(fallbackField)) {
            return null;
        }
        return metrics.path(fallbackField).asInt();
    }
}
