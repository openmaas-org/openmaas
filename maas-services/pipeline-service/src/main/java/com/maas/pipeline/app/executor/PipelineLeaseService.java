/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.app.support.PipelineMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * 流水线租约服务。
 *
 * <p>分层：app/executor。数据库 SKIP LOCKED 领取，支持多副本竞争与过期接管。</p>
 */
@Service
public class PipelineLeaseService {

    private static final Logger log = LoggerFactory.getLogger(PipelineLeaseService.class);

    private final PipelineRunRepository runRepository;
    private final long leaseSeconds;
    private final String workerId;
    private final PipelineMetrics metrics;

    public PipelineLeaseService(PipelineRunRepository runRepository,
                                PipelineMetrics metrics,
                                @Value("${maas.pipeline.executor.lease-seconds:60}") long leaseSeconds) {
        this.runRepository = runRepository;
        this.metrics = metrics;
        this.leaseSeconds = Math.max(15, leaseSeconds);
        this.workerId = buildWorkerId();
    }

    /** 领取下一个运行。 */
    public Optional<PipelineRun> claim() {
        OffsetDateTime leaseUntil = OffsetDateTime.now().plusSeconds(leaseSeconds);
        Optional<PipelineRun> run = runRepository.claimNext(workerId, leaseUntil);
        if (run.isPresent()) {
            log.info("[PIPELINE LEASE] claimed run={} worker={}", run.get().getRunId(), workerId);
            return run;
        }
        run = runRepository.claimExpired(workerId, leaseUntil);
        run.ifPresent(value -> {
            metrics.leaseReclaimed();
            log.warn("[PIPELINE LEASE] reclaimed expired run={} worker={}", value.getRunId(), workerId);
        });
        return run;
    }

    /** 续租。 */
    public boolean heartbeat(PipelineRun run) {
        return runRepository.renewLease(run.getId(), workerId,
                OffsetDateTime.now().plusSeconds(leaseSeconds));
    }

    /** 清理租约耗尽的运行。 */
    public int failExpired() {
        return runRepository.failExpiredLeases();
    }

    /** 当前 worker ID。 */
    public String workerId() {
        return workerId;
    }

    private static String buildWorkerId() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception ex) {  // noqa: BLE001
            host = "unknown";
        }
        return host + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
