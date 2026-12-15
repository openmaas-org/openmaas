/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.job;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据集扫描自动重试：FAILED 超退避后重试；耗尽 → ABANDONED。 */
@Component
public class DatasetScanAutoRetryJob {

    private static final Logger log = LoggerFactory.getLogger(DatasetScanAutoRetryJob.class);

    private final DatasetScanTaskRepository repository;
    private final DatasetScanTransitionService transitions;
    private final int maxAttempts;
    private final long backoffSeconds;

    public DatasetScanAutoRetryJob(DatasetScanTaskRepository repository,
                                   DatasetScanTransitionService transitions,
                                   @Value("${maas.dataset.asset.scan.auto-retry-max-attempts:3}") int maxAttempts,
                                   @Value("${maas.dataset.asset.scan.auto-retry-backoff-seconds:30}") long backoffSeconds) {
        this.repository = repository;
        this.transitions = transitions;
        this.maxAttempts = maxAttempts;
        this.backoffSeconds = Math.max(1, backoffSeconds);
    }

    /** 周期扫描（默认 30s）。 */
    @Scheduled(fixedDelayString = "${maas.dataset.asset.scan.auto-retry-ms:30000}")
    public void scan() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusSeconds(backoffSeconds);
        List<DatasetScanTask> failed = repository.listFailedFinishedBefore(cutoff, 200);
        for (DatasetScanTask task : failed) {
            int attempts = task.getRetryCount() == null ? 0 : task.getRetryCount();
            if (maxAttempts > 0 && attempts >= maxAttempts) {
                transitions.transition(task.getId(), DatasetScanEvent.RETRY_EXHAUSTED,
                        Map.of("finished_at", OffsetDateTime.now(),
                                "error_message", "auto retry exhausted after " + attempts + " attempts"),
                        "system", "auto_retry_exhausted");
            } else {
                Map<String, Object> sets = new LinkedHashMap<>();
                sets.put("finished_at", null);
                sets.put("started_at", null);
                sets.put("error_message", null);
                sets.put("retry_count", attempts + 1);
                transitions.transition(task.getId(), DatasetScanEvent.RETRY, sets, "system", "auto_retry");
            }
            log.info("[DATASET SCAN RETRY] task={} attempts={}", task.getId(), attempts);
        }
    }
}
