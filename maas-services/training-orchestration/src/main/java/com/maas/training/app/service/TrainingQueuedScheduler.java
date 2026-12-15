/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * queued 任务推进调度器（P0.3 单 GPU 槽位）。
 *
 * <p>分层：app/service。周期扫描 queued 任务，尝试在 GPU 槽位空闲后派发；
 * 单任务失败不影响其余任务。M0 单租户；多租户调度在 P1 收敛。</p>
 */
@Component
public class TrainingQueuedScheduler {

    private static final Logger log = LoggerFactory.getLogger(TrainingQueuedScheduler.class);

    private final TrainingJobDispatchService dispatchService;

    public TrainingQueuedScheduler(TrainingJobDispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    /** 周期推进 queued 任务。 */
    @Scheduled(fixedDelayString = "${maas.training.queue.poll-ms:10000}")
    public void scan() {
        try {
            dispatchService.dispatchQueued(TenantContext.getTenantId());
        } catch (Exception ex) {  // noqa: BLE001 - 调度线程不能中断
            log.warn("[TRAIN QUEUE] scan failed: {}", ex.getMessage());
        }
    }
}
