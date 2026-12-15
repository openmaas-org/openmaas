/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.job;

import com.maas.basemodel.app.service.ModelPullAppService;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 拉取任务自动重试：FAILED 且超过退避时间后自动重新下发，直到成功或任务被停止。
 *
 * <p>默认无限重试（``max-attempts=0``），可配置上限；永久错误直接放弃。</p>
 */
@Component
public class ModelPullAutoRetryJob {

    private static final Logger log = LoggerFactory.getLogger(ModelPullAutoRetryJob.class);

    private final ModelPullTaskRepository repository;
    private final ModelPullAppService appService;
    private final int maxAttempts;
    private final long backoffSeconds;

    public ModelPullAutoRetryJob(ModelPullTaskRepository repository,
                                 ModelPullAppService appService,
                                 @Value("${maas.pull.auto-retry-max-attempts:0}") int maxAttempts,
                                 @Value("${maas.pull.auto-retry-backoff-seconds:30}") long backoffSeconds) {
        this.repository = repository;
        this.appService = appService;
        this.maxAttempts = maxAttempts;
        this.backoffSeconds = Math.max(1, backoffSeconds);
    }

    /** 周期扫描（默认 30s）。 */
    @Scheduled(fixedDelayString = "${maas.pull.auto-retry-ms:30000}")
    public void scan() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusSeconds(backoffSeconds);
        List<ModelPullTask> failed = repository.listFailedFinishedBefore(cutoff, 200);
        for (ModelPullTask task : failed) {
            int attempts = task.getRetryCount() == null ? 0 : task.getRetryCount();
            if (isPermanent(task.getErrorMessage())) {
                appService.abandonFailed(task.getId(), "permanent error, no retry: " + task.getErrorMessage());
            } else if (maxAttempts > 0 && attempts >= maxAttempts) {
                appService.abandonFailed(task.getId(), "auto retry exhausted after " + attempts + " attempts");
            } else {
                try {
                    appService.retryFailed(task.getId());
                } catch (Exception ex) { // noqa: 单个失败不影响其余
                    log.warn("[PULL AUTO RETRY] failed task={} err={}", task.getId(), ex.getMessage());
                }
            }
        }
        if (!failed.isEmpty()) {
            log.info("[PULL AUTO RETRY] scanned={} cutoff={}", failed.size(), cutoff);
        }
    }

    /** 永久性错误（鉴权/不存在）不重试。 */
    private static boolean isPermanent(String message) {
        if (message == null) {
            return false;
        }
        return message.contains("401") || message.contains("403")
                || message.contains("404") || message.toLowerCase().contains("not found");
    }
}
