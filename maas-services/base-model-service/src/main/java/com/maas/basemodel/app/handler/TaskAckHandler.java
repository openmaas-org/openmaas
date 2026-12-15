/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_ACK：受理则任务转 running，拒绝则置 failed。
 *
 * <p>分层：app。幂等：终态任务忽略。</p>
 */
@Component
public class TaskAckHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskAckHandler.class);

    private final ModelPullTaskRepository pullTaskRepository;
    private final com.maas.basemodel.app.support.ModelPullTransitionService transitions;

    public TaskAckHandler(ModelPullTaskRepository pullTaskRepository,
                          com.maas.basemodel.app.support.ModelPullTransitionService transitions) {
        this.pullTaskRepository = pullTaskRepository;
        this.transitions = transitions;
    }

    /**
     * 处理受理确认。
     *
     * @param taskId  任务 ID 字符串
     * @param payload TASK_ACK 负载
     */
    public void handle(String taskId, WsPayloads.TaskAck payload) {
        ModelPullTask task = WsTaskSupport.load(pullTaskRepository, taskId);
        if (task == null || task.isTerminal() || task.getStatus() == PullStatus.PAUSED) {
            log.warn("ignore TASK_ACK for task {}", taskId);
            return;
        }
        if (task.getStatus() == PullStatus.RUNNING) {
            // 幂等：已在运行（重复 ACK / 重派）
            return;
        }
        if (payload.accepted()) {
            java.util.Map<String, Object> sets = new java.util.HashMap<>();
            sets.put("started_at", java.time.OffsetDateTime.now());
            sets.put("error_message", null);
            transitions.transition(task.getId(), PullEvent.ACCEPT, sets, "system", null);
            log.debug("[HUB TASK ACK] taskId={} accepted=true state=pending->running", taskId);
        } else if (payload.reason() != null && payload.reason().contains("already running")) {
            // 幂等：puller 仍在运行（进程内已受理），不置失败
            log.debug("[HUB TASK ACK] taskId={} ignored (already running)", taskId);
        } else {
            transitions.transition(task.getId(), PullEvent.FAIL,
                    java.util.Map.of("error_message", "puller rejected: " + payload.reason(),
                            "finished_at", java.time.OffsetDateTime.now()), "system", null);
            log.debug("[HUB TASK ACK] taskId={} accepted=false state=pending->failed reason={}",
                    taskId, payload.reason());
        }
    }
}
