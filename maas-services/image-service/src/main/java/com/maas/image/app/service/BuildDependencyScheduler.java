/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.support.SpecDependencies;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 依赖就绪扫描：waiting_for_dependency → ready（META_CHANGE）；超时 → ABANDONED(dependency_failed)。 */
@Service
public class BuildDependencyScheduler {

    private static final Logger log = LoggerFactory.getLogger(BuildDependencyScheduler.class);
    private static final int BATCH = 200;

    private final BuildTaskRepository taskRepository;
    private final BuildTaskEventRepository eventRepository;
    private final BuildTaskTransitionService transitionService;
    private final SpecDependencies specDependencies;
    private final BaseImageRepository baseImageRepository;
    private final long waitTtlMs;
    private final ImageMetricsService metrics;

    public BuildDependencyScheduler(BuildTaskRepository taskRepository, BuildTaskEventRepository eventRepository,
                                    BuildTaskTransitionService transitionService, SpecDependencies specDependencies,
                                    BaseImageRepository baseImageRepository,
                                    @Value("${maas.image.build.dependency.wait-ttl-ms:1800000}") long waitTtlMs,
                                    ImageMetricsService metrics) {
        this.taskRepository = taskRepository;
        this.eventRepository = eventRepository;
        this.transitionService = transitionService;
        this.specDependencies = specDependencies;
        this.baseImageRepository = baseImageRepository;
        this.waitTtlMs = waitTtlMs <= 0 ? 1800000 : waitTtlMs;
        this.metrics = metrics;
    }

    /** 周期扫描（默认 30s）：就绪/超时 + 跨构建级联 + 复活联动。 */
    @Scheduled(fixedDelayString = "${maas.image.build.dependency.scan-ms:30000}")
    public void scan() {
        OffsetDateTime now = OffsetDateTime.now();
        for (BuildTask t : taskRepository.listWaitingDependency(BATCH)) {
            SpecDependencies.Deps deps = specDependencies.extract(t.getSpecJson());
            // 跨构建依赖：上游产物任务已放弃/致命失败 → 下游放弃（级联）
            BuildTask producer = producerOf(deps);
            if (producer != null && upstreamFailed(producer)) {
                BuildTask ab = transitionService.transition(t.getId(), BuildEvent.REJECT, "system",
                        "{\"reason\":\"dependency_failed\"}");
                ab.setErrorCode("DEPENDENCY_FAILED");
                ab.setErrorMessage("dependency failed: " + deps.repository());
                taskRepository.update(ab);
                log.warn("[IMAGE BUILD DEP] cascade -> abandoned task={} upstream={}", t.getId(), producer.getId());
                continue;
            }
            boolean ready = deps != null && deps.repository() != null
                    && (deps.tag() == null || deps.tag().isBlank()
                        ? baseImageRepository.findByRepository(deps.repository())
                            .map(b -> b.localAvailable()).orElse(false)
                        : baseImageRepository.isLocalAvailable(deps.repository(), deps.tag()));
            if (ready) {
                taskRepository.setReason(t.getId(), "ready");
                eventRepository.appendTransition(t.getId(), "pending", "pending", "META_CHANGE", "system",
                        "{\"reason\":\"waiting_for_dependency->ready\"}", UUID.randomUUID().toString());
                metrics.buildDependency(true);
                log.info("[IMAGE BUILD DEP] ready task={} base={}", t.getId(), deps.repository());
            } else if (t.getCreatedAt() != null && now.isAfter(t.getCreatedAt().plusNanos(waitTtlMs * 1_000_000L))) {
                BuildTask ab = transitionService.transition(t.getId(), BuildEvent.REJECT, "system",
                        "{\"reason\":\"dependency_timeout\"}");
                ab.setErrorCode("DEPENDENCY_FAILED");
                ab.setErrorMessage("dependency timeout: " + deps.repository());
                taskRepository.update(ab);
                log.warn("[IMAGE BUILD DEP] timeout -> abandoned task={}", t.getId());
            }
        }
        // 复活联动：上游复活/成功 → 下游（因依赖失败而放弃）重新排队
        for (BuildTask t : taskRepository.listAbandonedByDependency(BATCH)) {
            SpecDependencies.Deps deps = specDependencies.extract(t.getSpecJson());
            BuildTask producer = producerOf(deps);
            if (producer == null) {
                continue;
            }
            String ps = producer.getStatus() == null ? "" : producer.getStatus().wire();
            if (ps.equals("pending") || ps.equals("queued") || ps.equals("running") || ps.equals("succeeded")) {
                transitionService.transition(t.getId(), BuildEvent.REVIVE, "system",
                        "{\"reason\":\"upstream_revived\"}");
                taskRepository.setReason(t.getId(), "waiting_for_dependency");
                taskRepository.clearRetryState(t.getId(), t.getRetryCount() == null ? 0 : t.getRetryCount());
                log.info("[IMAGE BUILD DEP] revive downstream task={} upstream={}", t.getId(), producer.getId());
            }
        }
    }

    /** 上游产物任务（按本任务依赖仓库匹配）。 */
    private BuildTask producerOf(SpecDependencies.Deps deps) {
        if (deps == null || deps.repository() == null) {
            return null;
        }
        return taskRepository.findLatestByOutputRepository(deps.repository()).orElse(null);
    }

    /** 上游是否已放弃/致命失败（不再产出）。 */
    private boolean upstreamFailed(BuildTask p) {
        if (p.getStatus() == com.maas.image.domain.vo.BuildStatus.ABANDONED) {
            return true;
        }
        if (p.getStatus() == com.maas.image.domain.vo.BuildStatus.FAILED) {
            int rc = p.getRetryCount() == null ? 0 : p.getRetryCount();
            int max = p.getMaxRetries() == null ? 3 : p.getMaxRetries();
            return "fatal".equals(p.getErrorClass()) || rc >= max;
        }
        return false;
    }
}
