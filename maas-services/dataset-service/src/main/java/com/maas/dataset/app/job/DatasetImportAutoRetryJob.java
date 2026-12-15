/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.job;

import com.maas.dataset.app.service.DatasetImportAppService;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 导入任务自动重试：FAILED 且超过退避时间后自动重新下发，直到成功或任务被停止。
 *
 * <p>分层：app.job。默认无限重试（``max-attempts=0``），可通过配置限制次数。</p>
 */
@Component
public class DatasetImportAutoRetryJob {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportAutoRetryJob.class);

    private final DatasetImportTaskRepository repository;
    private final DatasetImportAppService appService;
    private final int maxAttempts;
    private final long backoffSeconds;

    public DatasetImportAutoRetryJob(DatasetImportTaskRepository repository,
                                     DatasetImportAppService appService,
                                     @Value("${maas.dataset.import.auto-retry-max-attempts:0}") int maxAttempts,
                                     @Value("${maas.dataset.import.auto-retry-backoff-seconds:30}") long backoffSeconds) {
        this.repository = repository;
        this.appService = appService;
        this.maxAttempts = maxAttempts;
        this.backoffSeconds = Math.max(1, backoffSeconds);
    }

    /** 周期扫描（默认 30s）。 */
    @Scheduled(fixedDelayString = "${maas.dataset.import.auto-retry-ms:30000}")
    public void scan() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusSeconds(backoffSeconds);
        List<DatasetImportTask> failed = repository.listFailedFinishedBefore(cutoff, 200);
        for (DatasetImportTask task : failed) {
            int attempts = task.getRetryCount() == null ? 0 : task.getRetryCount();
            if (isPermanent(task.getErrorMessage())) {
                appService.abandonFailed(task.getId(), "permanent error, no retry: " + task.getErrorMessage());
            } else if (maxAttempts > 0 && attempts >= maxAttempts) {
                appService.abandonFailed(task.getId(), "auto retry exhausted after " + attempts + " attempts");
            } else {
                try {
                    appService.retryFailed(task.getId());
                } catch (Exception ex) { // noqa: 单个失败不影响其余
                    log.warn("[DATASET AUTO RETRY] failed task={} err={}", task.getId(), ex.getMessage());
                }
            }
        }
        if (!failed.isEmpty()) {
            log.info("[DATASET AUTO RETRY] scanned={} cutoff={}", failed.size(), cutoff);
        }
    }

    /** 永久性错误（鉴权/不存在）不重试，避免无意义循环。 */
    private static boolean isPermanent(String message) {
        if (message == null) {
            return false;
        }
        return message.contains("401") || message.contains("403")
                || message.contains("404") || message.toLowerCase().contains("not found");
    }
}
