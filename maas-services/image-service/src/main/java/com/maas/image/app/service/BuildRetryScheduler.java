/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/** 重试调度：扫描到期可重试失败任务，自动 RETRY（耗尽 RETRY_EXHAUSTED→ABANDONED）。 */
@Service
public class BuildRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(BuildRetryScheduler.class);
    private static final int BATCH = 200;

    private final BuildTaskRepository taskRepository;
    private final BuildTaskTransitionService transitionService;
    private final ImageMetricsService metrics;

    public BuildRetryScheduler(BuildTaskRepository taskRepository, BuildTaskTransitionService transitionService,
                               ImageMetricsService metrics) {
        this.taskRepository = taskRepository;
        this.transitionService = transitionService;
        this.metrics = metrics;
    }

    /** 周期扫描（默认 30s）。 */
    @Scheduled(fixedDelayString = "${maas.image.build.retry.scan-ms:30000}")
    public void scan() {
        OffsetDateTime now = OffsetDateTime.now();
        List<BuildTask> due = taskRepository.listDueRetry(now, BATCH);
        for (BuildTask t : due) {
            int rc = t.getRetryCount() == null ? 0 : t.getRetryCount();
            int max = t.getMaxRetries() == null ? 3 : t.getMaxRetries();
            try {
                if (rc >= max) {
                    transitionService.transition(t.getId(), BuildEvent.RETRY_EXHAUSTED, "system", null);
                    metrics.buildRetry(true);
                    log.warn("[IMAGE BUILD RETRY] exhausted -> abandoned task={} retry={}/{}", t.getId(), rc, max);
                } else {
                    transitionService.transition(t.getId(), BuildEvent.RETRY, "system", null);
                    taskRepository.clearRetryState(t.getId(), rc + 1);
                    metrics.buildRetry(false);
                    log.info("[IMAGE BUILD RETRY] auto retry task={} attempt={}/{}", t.getId(), rc + 1, max);
                }
            } catch (Exception ex) {  // noqa: BLE001
                log.debug("[IMAGE BUILD RETRY] skip task={}: {}", t.getId(), ex.getMessage());
            }
        }
    }
}
