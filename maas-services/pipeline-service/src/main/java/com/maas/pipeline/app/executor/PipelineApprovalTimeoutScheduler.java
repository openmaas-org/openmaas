/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.infrastructure.rpc.PipelineNotificationClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 审批超时提醒。仅提醒一次，不自动改变审批结论。
 *
 * <p>分层：app/executor。</p>
 */
@Component
public class PipelineApprovalTimeoutScheduler {

    private static final Logger log = LoggerFactory.getLogger(PipelineApprovalTimeoutScheduler.class);

    private final PipelineRunRepository runRepository;
    private final PipelineNotificationClient notificationClient;
    private final int timeoutHours;

    public PipelineApprovalTimeoutScheduler(PipelineRunRepository runRepository,
                                             PipelineNotificationClient notificationClient,
                                             @Value("${maas.pipeline.approval.timeout-hours:24}") int timeoutHours) {
        this.runRepository = runRepository;
        this.notificationClient = notificationClient;
        this.timeoutHours = Math.max(1, timeoutHours);
    }

    /** 扫描超时审批。 */
    @Scheduled(fixedDelayString = "${maas.pipeline.approval.scan-interval-ms:600000}",
            initialDelayString = "${maas.pipeline.approval.initial-delay-ms:30000}")
    public void scan() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusHours(timeoutHours);
        for (var run : runRepository.findPendingApprovalBefore(cutoff, 100)) {
            notificationClient.approvalTimeout(run);
            run.setApprovalTimeoutNotified(true);
            runRepository.update(run);
            log.info("[PIPELINE APPROVAL] timeout run={}", run.getRunId());
        }
    }
}
