/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * STOPPING 超时回收：运行时未确认停止时置 FAILED，避免永久停止中。
 *
 * <p>分层：app/service。</p>
 */
@Component
public class InferenceStopReaper {

    private static final Logger log = LoggerFactory.getLogger(InferenceStopReaper.class);

    private final InferenceInstanceRepository instanceRepository;
    private final com.maas.serving.app.support.InferenceEventPublisher eventPublisher;
    private final long timeoutSeconds;

    public InferenceStopReaper(InferenceInstanceRepository instanceRepository,
                               com.maas.serving.app.support.InferenceEventPublisher eventPublisher,
                               @Value("${maas.serving.stop.timeout-seconds:60}") long timeoutSeconds) {
        this.instanceRepository = instanceRepository;
        this.eventPublisher = eventPublisher;
        this.timeoutSeconds = Math.max(5, timeoutSeconds);
    }

    /** 周期扫描 STOPPING。 */
    @Scheduled(fixedDelayString = "${maas.serving.stop.scan-interval-ms:10000}")
    public void scan() {
        List<InferenceInstance> stopping = instanceRepository.findByStatus(InstanceStatus.STOPPING);
        if (stopping == null) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusSeconds(timeoutSeconds);
        for (InferenceInstance instance : stopping) {
            OffsetDateTime base = instance.getUpdatedAt() != null ? instance.getUpdatedAt() : instance.getStoppedAt();
            if (base == null || base.isAfter(cutoff)) {
                continue;
            }
            instance.markFailed("stop timeout after " + timeoutSeconds + "s");
            instanceRepository.update(instance);
            eventPublisher.publish(instance);
            log.warn("[INFER STOP] instance={} timeout -> FAILED", instance.getId());
        }
    }
}
