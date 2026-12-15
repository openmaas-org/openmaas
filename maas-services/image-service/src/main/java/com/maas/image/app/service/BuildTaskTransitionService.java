/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.entity.BuildTaskStateMachine;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildStatus;
import com.maas.image.app.support.BuildTtl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 构建任务状态转换唯一入口（ADR-0012）：状态机判定 + CAS + 审计。
 *
 * <p>冲突时重读最新状态并重试（≤3 次）。</p>
 */
@Service
public class BuildTaskTransitionService {

    private static final Logger log = LoggerFactory.getLogger(BuildTaskTransitionService.class);
    private static final int MAX_CAS_RETRY = 3;

    private final BuildTaskRepository taskRepository;
    private final BuildTaskEventRepository eventRepository;
    private final BuildTtl buildTtl;
    private final ImageMetricsService metrics;
    private final com.maas.image.app.support.BuildTaskEventPublisher eventPublisher;

    public BuildTaskTransitionService(BuildTaskRepository taskRepository,
                                      BuildTaskEventRepository eventRepository,
                                      BuildTtl buildTtl, ImageMetricsService metrics,
                                      com.maas.image.app.support.BuildTaskEventPublisher eventPublisher) {
        this.taskRepository = taskRepository;
        this.eventRepository = eventRepository;
        this.buildTtl = buildTtl;
        this.metrics = metrics;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 执行状态转换。
     *
     * @param id        任务 ID
     * @param event     事件
     * @param operator  操作人（system/user）
     * @param detailJson detail JSON（可空）
     * @return 转换后的任务
     */
    public BuildTask transition(Long id, BuildEvent event, String operator, String detailJson) {
        for (int attempt = 0; attempt < MAX_CAS_RETRY; attempt++) {
            BuildTask task = taskRepository.findById(id)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "构建任务不存在: " + id));
            BuildStatus from = task.getStatus();
            BuildStatus to = BuildTaskStateMachine.target(from, event);
            if (to == null) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "非法状态转换: " + (from == null ? "null" : from.wire()) + " + " + event);
            }
            Map<String, Object> sets = new HashMap<>();
            sets.put("status", to.wire());
            if (to == BuildStatus.RUNNING) {
                if (task.getStartedAt() == null) {
                    sets.put("started_at", OffsetDateTime.now());
                }
                sets.put("phase_started_at", OffsetDateTime.now());
                sets.put("heartbeat_deadline", OffsetDateTime.now().plus(buildTtl.forPhase(task.getPhase())));
            }
            if (to.isTerminal()) {
                sets.put("finished_at", OffsetDateTime.now());
            }
            int version = task.getVersion() == null ? 0 : task.getVersion();
            int rows = taskRepository.casUpdate(id, from.wire(), version, sets);
            if (rows == 1) {
                eventRepository.appendTransition(id, from.wire(), to.wire(), event.name(), operator,
                        detailJson, UUID.randomUUID().toString());
                if (to == BuildStatus.ABANDONED) {
                    metrics.buildAbandoned();
                }
                log.debug("[IMAGE BUILD FSM] task={} {} + {} -> {}", id, from.wire(), event, to.wire());
                com.maas.image.domain.entity.BuildTask updated =
                        taskRepository.findById(id).orElseThrow();
                eventPublisher.publish(updated);
                return updated;
            }
            metrics.buildCasConflict();
            log.info("[IMAGE BUILD FSM] CAS conflict task={} from={} version={} retry={}", id, from.wire(),
                    version, attempt + 1);
        }
        throw new BizException(ErrorCode.DATA_CONFLICT, "状态转换冲突，请重试");
    }

    /** 是否可转换（不抛异常）。 */
    public boolean can(Long id, BuildEvent event) {
        return taskRepository.findById(id)
                .map(t -> BuildTaskStateMachine.can(t.getStatus(), event)).orElse(false);
    }
}
