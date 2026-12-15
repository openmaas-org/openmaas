/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.job;

import com.maas.common.task.lifecycle.WatchdogPolicy;
import com.maas.dataset.app.support.DatasetScanTransitionService;
import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.repository.DatasetScanTaskRepository;
import com.maas.dataset.domain.vo.DatasetScanEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;

/** 数据集收尾扫描看门狗：RUNNING 超时 → FAILED。 */
@Component
public class DatasetScanWatchdog {

    private static final Logger log = LoggerFactory.getLogger(DatasetScanWatchdog.class);

    private final DatasetScanTaskRepository repository;
    private final DatasetScanTransitionService transitions;
    private final WatchdogPolicy policy;
    private final boolean enabled;

    public DatasetScanWatchdog(DatasetScanTaskRepository repository,
                               DatasetScanTransitionService transitions,
                               @Value("${maas.dataset.asset.scan.watchdog-ttl-ms:1800000}") long ttlMs,
                               @Value("${maas.dataset.asset.scan.watchdog-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.transitions = transitions;
        this.policy = new WatchdogPolicy(ttlMs);
        this.enabled = enabled;
    }

    /** 周期巡检（默认 60s）。 */
    @Scheduled(fixedDelayString = "${maas.dataset.asset.scan.watchdog-ms:60000}")
    public void scan() {
        if (!enabled || policy.ttlMs() <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusNanos(policy.ttlMs() * 1_000_000L);
        for (DatasetScanTask task : repository.listRunningStartedBefore(cutoff, 200)) {
            transitions.transition(task.getId(), DatasetScanEvent.FAIL,
                    Map.of("error_message", "scan timeout", "finished_at", OffsetDateTime.now()),
                    "system", "watchdog_timeout");
            log.warn("[DATASET SCAN WATCHDOG] timeout task={}", task.getId());
        }
    }
}
