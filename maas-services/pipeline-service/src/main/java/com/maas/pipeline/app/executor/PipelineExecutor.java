/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.maas.pipeline.domain.entity.PipelineRun;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 流水线执行器。
 *
 * <p>分层：app/executor。单进程可配置并发；多副本通过数据库租约互斥。</p>
 */
@Component
public class PipelineExecutor {

    private static final Logger log = LoggerFactory.getLogger(PipelineExecutor.class);

    private final PipelineLeaseService leaseService;
    private final PipelineExecutionEngine engine;
    private final boolean enabled;
    private final long heartbeatSeconds;
    private final ScheduledExecutorService heartbeatPool =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "pipeline-heartbeat");
                thread.setDaemon(true);
                return thread;
            });
    private final Semaphore slots;
    private final ExecutorService runPool;

    public PipelineExecutor(PipelineLeaseService leaseService,
                            PipelineExecutionEngine engine,
                            @Value("${maas.pipeline.executor.enabled:true}") boolean enabled,
                            @Value("${maas.pipeline.executor.heartbeat-seconds:20}") long heartbeatSeconds,
                            @Value("${maas.pipeline.executor.max-concurrent:1}") int maxConcurrent) {
        this.leaseService = leaseService;
        this.engine = engine;
        this.enabled = enabled;
        this.heartbeatSeconds = Math.max(5, heartbeatSeconds);
        int concurrency = Math.max(1, Math.min(32, maxConcurrent));
        this.slots = new Semaphore(concurrency);
        this.runPool = Executors.newFixedThreadPool(concurrency, r -> {
            Thread thread = new Thread(r, "pipeline-runner");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** 周期领取并执行。 */
    @Scheduled(fixedDelayString = "${maas.pipeline.executor.poll-interval-ms:5000}",
            initialDelayString = "${maas.pipeline.executor.initial-delay-ms:10000}")
    public void poll() {
        if (!enabled) {
            return;
        }
        try {
            leaseService.failExpired();
            while (slots.tryAcquire()) {
                Optional<PipelineRun> claimed;
                try {
                    claimed = leaseService.claim();
                } catch (Exception ex) {  // noqa: BLE001 - 释放槽位后继续
                    slots.release();
                    throw ex;
                }
                if (claimed.isEmpty()) {
                    slots.release();
                    return;
                }
                PipelineRun run = claimed.get();
                runPool.submit(() -> {
                    try {
                        execute(run);
                    } finally {
                        slots.release();
                    }
                });
            }
        } catch (Exception ex) {  // noqa: BLE001 - 轮询异常不终止调度
            log.error("[PIPELINE EXECUTOR] poll failed: {}", ex.getMessage(), ex);
        }
    }

    private void execute(PipelineRun run) {
        AtomicBoolean leaseValid = new AtomicBoolean(true);
        ScheduledFuture<?> heartbeat = heartbeatPool.scheduleAtFixedRate(() -> {
            try {
                if (!leaseService.heartbeat(run)) {
                    leaseValid.set(false);
                    log.warn("[PIPELINE LEASE] lost run={} worker={}", run.getRunId(), leaseService.workerId());
                }
            } catch (Exception ex) {  // noqa: BLE001
                leaseValid.set(false);
                log.warn("[PIPELINE LEASE] heartbeat failed run={}: {}", run.getRunId(), ex.getMessage());
            }
        }, heartbeatSeconds, heartbeatSeconds, TimeUnit.SECONDS);
        try {
            engine.execute(run, leaseValid::get);
        } catch (Exception ex) {  // noqa: BLE001 - 运行异常保留状态
            log.error("[PIPELINE EXECUTOR] run={} failed: {}", run.getRunId(), ex.getMessage(), ex);
        } finally {
            heartbeat.cancel(false);
        }
    }
}
