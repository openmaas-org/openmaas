/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.BuildEventView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 迟到结果对账（ADR-0012/0013）：builder 已成功推送但管理面未落产物（终态后到达 / 上报丢失）。
 *
 * <p>不改变任务状态（终态不可回溯），仅回放已持久化的 succeeded result 事件补记产物/索引。</p>
 */
@Service
public class BuildLateResultReconciler {

    private static final Logger log = LoggerFactory.getLogger(BuildLateResultReconciler.class);

    private final BuildTaskRepository taskRepository;
    private final BuildTaskEventRepository eventRepository;
    private final ImageArtifactRepository artifactRepository;
    private final BuildTaskService buildTaskService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final int lookbackHours;
    private final int batch;

    public BuildLateResultReconciler(BuildTaskRepository taskRepository,
                                     BuildTaskEventRepository eventRepository,
                                     ImageArtifactRepository artifactRepository,
                                     BuildTaskService buildTaskService,
                                     ObjectMapper objectMapper,
                                     @Value("${maas.image.build.reconcile.enabled:true}") boolean enabled,
                                     @Value("${maas.image.build.reconcile.lookback-hours:24}") int lookbackHours,
                                     @Value("${maas.image.build.reconcile.batch:200}") int batch) {
        this.taskRepository = taskRepository;
        this.eventRepository = eventRepository;
        this.artifactRepository = artifactRepository;
        this.buildTaskService = buildTaskService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.lookbackHours = lookbackHours;
        this.batch = batch;
    }

    /** 周期巡检（默认 120s）：回放已结束任务中缺失产物的 succeeded result。 */
    @Scheduled(fixedDelayString = "${maas.image.build.reconcile-ms:120000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        OffsetDateTime since = OffsetDateTime.now().minusHours(Math.max(1, lookbackHours));
        List<BuildTask> candidates = taskRepository.listFinishedSince(since, Math.max(1, batch));
        int reconciled = 0;
        for (BuildTask task : candidates) {
            try {
                if (artifactRepository.findByBuildId(task.getId()).isPresent()) {
                    continue;
                }
                if (task.getImageDigest() != null && !task.getImageDigest().isBlank()) {
                    continue;   // 已对账（回填过镜像元数据）→ 避免重复补记
                }
                JsonNode result = findSucceededResult(task.getId());
                if (result == null) {
                    continue;
                }
                if (buildTaskService.reconcileLateResult(task, result, "reconciler")) {
                    reconciled++;
                }
            } catch (Exception ex) {  // noqa: BLE001 - 单任务失败不影响本轮
                log.warn("[IMAGE BUILD RECONCILE] task={} failed: {}", task.getId(), ex.getMessage());
            }
        }
        if (reconciled > 0) {
            log.info("[IMAGE BUILD RECONCILE] reconciled {} late result(s) since {}", reconciled, since);
        }
    }

    /** 在已持久化事件中查找 succeeded 的 result 事件（含 image 载荷）。 */
    private JsonNode findSucceededResult(Long buildId) {
        for (BuildEventView ev : eventRepository.listAfter(buildId, 0, 2000)) {
            if (!"result".equals(ev.type()) || ev.payload() == null || ev.payload().isBlank()) {
                continue;
            }
            try {
                JsonNode node = objectMapper.readTree(ev.payload());
                if ("succeeded".equals(node.path("status").asText())) {
                    return node;
                }
            } catch (Exception ignored) {  // noqa: BLE001 - 跳过非法载荷
                // 继续扫描下一条
            }
        }
        return null;
    }
}
