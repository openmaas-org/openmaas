/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.support.BuildRetryPolicy;
import com.maas.image.app.support.BuildTtl;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 构建任务心跳/TTL 巡检：RUNNING 超时 → FAILED(timeout)；CANCELLING 超时 → CANCELLED(cleanup_error=timeout)。 */
@Service
public class BuildTaskWatchdog {

    private static final Logger log = LoggerFactory.getLogger(BuildTaskWatchdog.class);
    private static final int BATCH = 200;

    private final BuildTaskRepository taskRepository;
    private final BuildTaskTransitionService transitionService;
    private final BuildTtl ttl;
    private final BuildRetryPolicy retryPolicy;
    private final ImageMetricsService metrics;

    public BuildTaskWatchdog(BuildTaskRepository taskRepository, BuildTaskTransitionService transitionService,
                             BuildTtl ttl, BuildRetryPolicy retryPolicy, ImageMetricsService metrics) {
        this.taskRepository = taskRepository;
        this.transitionService = transitionService;
        this.ttl = ttl;
        this.retryPolicy = retryPolicy;
        this.metrics = metrics;
    }

    /** 周期巡检（默认 30s）。 */
    @Scheduled(fixedDelayString = "${maas.image.build.watchdog-ms:30000}")
    public void scan() {
        OffsetDateTime now = OffsetDateTime.now();
        // 1) RUNNING 心跳超时 → FAILED(timeout)
        List<BuildTask> stale = taskRepository.listRunningTimedOut(now, BATCH);
        for (BuildTask t : stale) {
            try {
                BuildTask failed = transitionService.transition(t.getId(), BuildEvent.TIMEOUT, "system",
                        "{\"reason\":\"timeout\",\"phase\":\"" + safe(t.getPhase()) + "\"}");
                failed.setErrorCode("TIMEOUT");
                failed.setErrorMessage("timeout phase=" + safe(t.getPhase()));
                String cls = retryPolicy.classify("TIMEOUT", failed.getErrorMessage());
                failed.setErrorClass(cls);
                int rc = failed.getRetryCount() == null ? 0 : failed.getRetryCount();
                int max = failed.getMaxRetries() == null ? 3 : failed.getMaxRetries();
                if ("retryable".equals(cls) && rc < max) {
                    failed.setNextRetryAt(OffsetDateTime.now().plusNanos(retryPolicy.backoffMs(rc) * 1_000_000L));
                }
                taskRepository.update(failed);
                metrics.buildTimeout();
                log.warn("[IMAGE BUILD WATCHDOG] timeout -> failed task={} phase={}", t.getId(), t.getPhase());
            } catch (Exception ex) {  // noqa: BLE001
                log.debug("[IMAGE BUILD WATCHDOG] skip task={}: {}", t.getId(), ex.getMessage());
            }
        }
        // 2) CANCELLING 清理超时 → CANCELLED(cleanup_error=timeout)
        OffsetDateTime cancelDeadline = now.minus(ttl.cancelling());
        for (BuildTask t : taskRepository.listCancellingStale(cancelDeadline, BATCH)) {
            Map<String, Object> sets = new HashMap<>();
            sets.put("status", BuildStatus.CANCELLED.wire());
            sets.put("finished_at", now);
            sets.put("cleanup_error", "timeout");
            int v = t.getVersion() == null ? 0 : t.getVersion();
            int rows = taskRepository.casUpdate(t.getId(), BuildStatus.CANCELLING.wire(), v, sets);
            if (rows == 1) {
                log.warn("[IMAGE BUILD WATCHDOG] cancelling timeout -> cancelled task={}", t.getId());
            }
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
