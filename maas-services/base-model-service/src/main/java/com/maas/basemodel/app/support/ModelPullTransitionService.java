/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.support;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.statemachine.ModelPullStateMachine;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 拉取任务转换：CAS 持久化 + 事件追加（单入口，领域差异仅传 sets）。 */
@Service
public class ModelPullTransitionService {

    private static final Logger log = LoggerFactory.getLogger(ModelPullTransitionService.class);
    private static final int CAS_ATTEMPTS = 3;

    private final ModelPullTaskRepository repository;
    private final ModelPullEventPort eventPort;
    private final PullTaskEventPublisher eventPublisher;

    public ModelPullTransitionService(ModelPullTaskRepository repository,
                                      ModelPullEventPort eventPort,
                                      PullTaskEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPort = eventPort;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 执行一次状态转换（CAS + 事件）。
     *
     * @param taskId    任务 ID
     * @param event     事件
     * @param extraSets 附加更新列（可空）
     * @param operator  操作人（system/user）
     * @param detail    明细（可空）
     * @return 转换后的任务（终态任务原样返回）
     */
    public ModelPullTask transition(long taskId, PullEvent event, Map<String, Object> extraSets,
                                    String operator, String detail) {
        for (int attempt = 1; attempt <= CAS_ATTEMPTS; attempt++) {
            ModelPullTask task = repository.findById(taskId)
                    .orElseThrow(() -> new BizException(ErrorCode.PULL_TASK_NOT_FOUND, "拉取任务不存在: " + taskId));
            if (task.isTerminal()) {
                return task;
            }
            PullStatus from = task.getStatus();
            PullStatus to = ModelPullStateMachine.INSTANCE.transition(from, event);
            Map<String, Object> sets = new LinkedHashMap<>();
            if (extraSets != null) {
                sets.putAll(extraSets);
            }
            sets.put("status", to.wire());
            int rows = repository.casUpdate(taskId, from.wire(), version(task), sets);
            if (rows == 1) {
                eventPort.append(taskId, event.name().toLowerCase(), from.wire(), to.wire(),
                        operator, detail, null);
                ModelPullTask updated = repository.findById(taskId).orElse(task);
                eventPublisher.publish(updated);
                return updated;
            }
            log.debug("[PULL TASK CAS] conflict task={} attempt={}", taskId, attempt);
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "拉取任务状态冲突，请重试: " + taskId);
    }

    private static int version(ModelPullTask task) {
        return task.getVersion() == null ? 0 : task.getVersion();
    }
}
