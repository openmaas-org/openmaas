/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.job;

import com.maas.basemodel.app.support.ModelPullTransitionService;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.common.task.lifecycle.WatchdogPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;

/** 拉取任务看门狗：RUNNING 且「无进展(updated_at)」超时 → FAILED（使用内核 WatchdogPolicy）。
 *  按最后活动时间而非开始时间判定：大模型长时间下载只要持续上报进度即不误杀。 */
@Component
public class ModelPullWatchdog {

    private static final Logger log = LoggerFactory.getLogger(ModelPullWatchdog.class);

    private final ModelPullTaskRepository repository;
    private final ModelPullTransitionService transitions;
    private final WatchdogPolicy policy;
    private final boolean enabled;

    public ModelPullWatchdog(ModelPullTaskRepository repository,
                             ModelPullTransitionService transitions,
                             @Value("${maas.pull.watchdog-ttl-ms:1800000}") long ttlMs,
                             @Value("${maas.pull.watchdog-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.transitions = transitions;
        this.policy = new WatchdogPolicy(ttlMs);
        this.enabled = enabled;
    }

    /** 周期巡检（默认 60s）。 */
    @Scheduled(fixedDelayString = "${maas.pull.watchdog-ms:60000}")
    public void scan() {
        if (!enabled || policy.ttlMs() <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusNanos(policy.ttlMs() * 1_000_000L);
        for (ModelPullTask task : repository.listRunningStaleBefore(cutoff, 200)) {
            transitions.transition(task.getId(), PullEvent.FAIL,
                    Map.of("error_message", "pull inactive timeout",
                            "finished_at", OffsetDateTime.now()), "system", "watchdog_timeout");
            log.warn("[PULL WATCHDOG] no progress task={} updatedAt={}", task.getId(), task.getUpdatedAt());
        }
    }
}
