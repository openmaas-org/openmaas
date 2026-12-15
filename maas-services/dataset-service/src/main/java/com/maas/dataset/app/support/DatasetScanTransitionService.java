/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.repository.DatasetScanTaskRepository;
import com.maas.dataset.domain.statemachine.DatasetScanStateMachine;
import com.maas.dataset.domain.vo.DatasetScanEvent;
import com.maas.dataset.domain.vo.DatasetScanStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 数据集扫描任务转换：CAS + 事件（单入口）。 */
@Service
public class DatasetScanTransitionService {

    private static final Logger log = LoggerFactory.getLogger(DatasetScanTransitionService.class);
    private static final int CAS_ATTEMPTS = 3;

    private final DatasetScanTaskRepository repository;
    private final DatasetScanEventPort eventPort;
    private final DatasetScanEventPublisher eventPublisher;

    public DatasetScanTransitionService(DatasetScanTaskRepository repository,
                                        DatasetScanEventPort eventPort,
                                        DatasetScanEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPort = eventPort;
        this.eventPublisher = eventPublisher;
    }

    /** 执行一次状态转换。 */
    public DatasetScanTask transition(long taskId, DatasetScanEvent event, Map<String, Object> extraSets,
                                      String operator, String detail) {
        return transition(taskId, event, extraSets, operator, detail, null, null);
    }

    /**
     * 执行一次状态转换（含触发目标/阶段）。
     *
     * @param groupKey 触发目标（分组键；任务级为 null）
     * @param phase    进度阶段（progress 事件；其它为 null）
     */
    public DatasetScanTask transition(long taskId, DatasetScanEvent event, Map<String, Object> extraSets,
                                      String operator, String detail, String groupKey, String phase) {
        for (int attempt = 1; attempt <= CAS_ATTEMPTS; attempt++) {
            DatasetScanTask task = repository.findById(taskId)
                    .orElseThrow(() -> new BizException(ErrorCode.SCAN_TASK_NOT_FOUND, "扫描任务不存在: " + taskId));
            if (task.isTerminal()) {
                return task;
            }
            DatasetScanStatus from = task.getStatus();
            DatasetScanStatus to = DatasetScanStateMachine.INSTANCE.transition(from, event);
            Map<String, Object> sets = new LinkedHashMap<>();
            if (extraSets != null) {
                sets.putAll(extraSets);
            }
            sets.put("status", to.wire());
            int rows = repository.casUpdate(taskId, from.wire(),
                    task.getVersion() == null ? 0 : task.getVersion(), sets);
            if (rows == 1) {
                eventPort.append(taskId, groupKey, event.name().toLowerCase(), from.wire(), to.wire(),
                        operator, detail, phase, com.baomidou.mybatisplus.core.toolkit.IdWorker.getIdStr());
                DatasetScanTask updated = repository.findById(taskId).orElse(task);
                eventPublisher.publish(updated, groupKey, phase);
                return updated;
            }
            log.debug("[DATASET SCAN CAS] conflict task={} attempt={}", taskId, attempt);
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "扫描任务状态冲突，请重试: " + taskId);
    }
}
