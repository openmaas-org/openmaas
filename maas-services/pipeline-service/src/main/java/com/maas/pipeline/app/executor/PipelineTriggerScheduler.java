/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.maas.pipeline.app.service.PipelineTriggerService;
import com.maas.pipeline.domain.entity.PipelineTrigger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Cron 触发器调度器。
 *
 * <p>分层：app/executor。先条件推进 next_run_at，抢到后再创建运行。</p>
 */
@Component
public class PipelineTriggerScheduler {

    private static final Logger log = LoggerFactory.getLogger(PipelineTriggerScheduler.class);

    private final PipelineTriggerService service;

    public PipelineTriggerScheduler(PipelineTriggerService service) {
        this.service = service;
    }

    /** 每分钟扫描到期触发器。 */
    @Scheduled(fixedDelayString = "${maas.pipeline.trigger.scan-interval-ms:60000}",
            initialDelayString = "${maas.pipeline.trigger.initial-delay-ms:30000}")
    public void scan() {
        List<PipelineTrigger> due = service.due(20);
        for (PipelineTrigger trigger : due) {
            try {
                if (!service.markFired(trigger)) {
                    continue;
                }
                service.invoke(trigger);
                log.info("[PIPELINE TRIGGER] fired id={} name={}", trigger.getId(), trigger.getName());
            } catch (Exception ex) {  // noqa: BLE001 - 单触发器失败不阻断其他
                log.warn("[PIPELINE TRIGGER] failed id={}: {}", trigger.getId(), ex.getMessage());
            }
        }
    }
}
