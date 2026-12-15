/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.maas.pipeline.domain.repository.PipelineRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 运行取消协调器。
 *
 * <p>分层：app/executor。运行中的取消请求由独立调度处理，调用当前阶段取消回调和状态收口。</p>
 */
@Component
public class PipelineCancelScheduler {

    private static final Logger log = LoggerFactory.getLogger(PipelineCancelScheduler.class);

    private final PipelineRunRepository runRepository;
    private final PipelineExecutionEngine engine;

    public PipelineCancelScheduler(PipelineRunRepository runRepository, PipelineExecutionEngine engine) {
        this.runRepository = runRepository;
        this.engine = engine;
    }

    /** 周期处理取消请求。 */
    @Scheduled(fixedDelayString = "${maas.pipeline.cancel.scan-interval-ms:5000}",
            initialDelayString = "${maas.pipeline.cancel.initial-delay-ms:15000}")
    public void scan() {
        for (var run : runRepository.findRunningCancelRequested()) {
            try {
                engine.cancel(run);
                log.info("[PIPELINE CANCEL] run={} cancelled", run.getRunId());
            } catch (Exception ex) {  // noqa: BLE001
                log.warn("[PIPELINE CANCEL] run={} failed: {}", run.getRunId(), ex.getMessage());
            }
        }
    }
}
