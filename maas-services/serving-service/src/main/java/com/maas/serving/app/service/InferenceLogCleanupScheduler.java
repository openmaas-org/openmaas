/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 推理日志保留策略：按时间（默认 7 天）与每端点行数（默认 200k）清理。
 *
 * <p>分层：app。清理失败不影响主流程。</p>
 */
@Component
public class InferenceLogCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(InferenceLogCleanupScheduler.class);

    private final InferenceLogService logService;
    private final boolean enabled;
    private final int retentionDays;
    private final int maxRowsPerEndpoint;

    public InferenceLogCleanupScheduler(
            InferenceLogService logService,
            @Value("${maas.serving.log.cleanup-enabled:true}") boolean enabled,
            @Value("${maas.serving.log.retention-days:7}") int retentionDays,
            @Value("${maas.serving.log.max-rows-per-endpoint:200000}") int maxRowsPerEndpoint) {
        this.logService = logService;
        this.enabled = enabled;
        this.retentionDays = Math.max(1, retentionDays);
        this.maxRowsPerEndpoint = Math.max(1000, maxRowsPerEndpoint);
    }

    /** 每日清理一次；首次启动延后 5 分钟。 */
    @Scheduled(initialDelayString = "${maas.serving.log.cleanup-initial-delay-ms:300000}",
            fixedDelayString = "${maas.serving.log.cleanup-interval-ms:86400000}")
    public void cleanup() {
        if (!enabled) {
            return;
        }
        try {
            int expired = logService.cleanupBefore(OffsetDateTime.now().minusDays(retentionDays));
            int excess = logService.cleanupExcess(maxRowsPerEndpoint);
            if (expired > 0 || excess > 0) {
                log.info("[INFER LOG CLEANUP] expired={} excess={} retentionDays={} maxRows={}",
                        expired, excess, retentionDays, maxRowsPerEndpoint);
            }
        } catch (Exception ex) {  // noqa: BLE001 - 后台清理失败不影响服务
            log.warn("[INFER LOG CLEANUP] failed: {}", ex.getMessage());
        }
    }
}
