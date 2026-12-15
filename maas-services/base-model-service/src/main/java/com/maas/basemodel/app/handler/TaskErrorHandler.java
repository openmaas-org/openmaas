/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_ERROR：任务置 failed 并记录原因。
 *
 * <p>分层：app。基模状态保持不变，允许后续重新拉取。</p>
 */
@Component
public class TaskErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskErrorHandler.class);

    private final ModelPullTaskRepository pullTaskRepository;
    private final com.maas.basemodel.app.support.ModelPullTransitionService transitions;

    public TaskErrorHandler(ModelPullTaskRepository pullTaskRepository,
                            com.maas.basemodel.app.support.ModelPullTransitionService transitions) {
        this.pullTaskRepository = pullTaskRepository;
        this.transitions = transitions;
    }

    /**
     * 处理失败上报。
     *
     * @param taskId  任务 ID 字符串
     * @param payload 错误负载
     */
    public void handle(String taskId, WsPayloads.TaskError payload) {
        ModelPullTask task = WsTaskSupport.load(pullTaskRepository, taskId);
        if (task == null || task.isTerminal()) {
            log.warn("ignore TASK_ERROR for task {}", taskId);
            return;
        }
        transitions.transition(task.getId(), PullEvent.FAIL,
                java.util.Map.of("error_message", payload.code() + ": " + payload.message(),
                        "finished_at", java.time.OffsetDateTime.now()), "system", null);
        log.warn("[HUB TASK ERROR] taskId={} errorCode={} errorMessage={} state->failed",
                taskId, payload.code(), payload.message());
    }
}
