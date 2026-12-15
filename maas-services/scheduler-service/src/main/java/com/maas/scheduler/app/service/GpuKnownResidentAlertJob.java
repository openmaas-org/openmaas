/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 已知驻留告警：imagegen 等 worker 有运行占用但没有对应 GPU lease 时写入事件。
 *
 * <p>这是过渡态告警，不自动终止进程；imagegen 正式启用 residency lease 后自然归零。</p>
 */
@Component
public class GpuKnownResidentAlertJob {

    /** 日志。 */
    private static final Logger log = LoggerFactory.getLogger(GpuKnownResidentAlertJob.class);
    /** 单节点事件写入节流（毫秒）。 */
    private static final long THROTTLE_MS = 60_000L;

    /** 用量聚合。 */
    private final GpuUsageService usageService;
    /** GPU 事件写入。 */
    private final GpuEventService eventService;
    /** 节点最近告警时间。 */
    private final Map<String, Long> lastAlertAt = new HashMap<>();

    public GpuKnownResidentAlertJob(GpuUsageService usageService, GpuEventService eventService) {
        this.usageService = usageService;
        this.eventService = eventService;
    }

    /** 周期检查已知驻留；每个节点 5 分钟最多写一次。 */
    @Scheduled(fixedDelayString = "${maas.gpu.known-resident.check-interval-ms:60000}")
    public void check() {
        GpuResponses.UsageView usage = usageService.usage();
        long now = System.currentTimeMillis();
        java.util.Set<String> activeNodes = new java.util.HashSet<>();
        for (GpuResponses.UnmanagedView item : usage.unmanaged()) {
            if (item.nodeId() != null) {
                activeNodes.add(item.nodeId());
            }
        }
        lastAlertAt.keySet().removeIf(nodeId -> !activeNodes.contains(nodeId));
        for (GpuResponses.UnmanagedView item : usage.unmanaged()) {
            if (!"RESIDENT_UNLEASED".equals(item.managedStatus()) || item.nodeId() == null) {
                continue;
            }
            String key = item.nodeId();
            if (now - lastAlertAt.getOrDefault(key, 0L) < THROTTLE_MS) {
                continue;
            }
            lastAlertAt.put(key, now);
            try {
                eventService.recordSystem(TenantContext.getTenantId(), "known_resident",
                        item.nodeId(), item.deviceIndex(), "known resident without GPU lease",
                        Map.of("worker", item.knownWorker() == null ? "" : item.knownWorker(),
                                "container", item.containerName() == null ? "" : item.containerName(),
                                "vramUsedBytes", item.vramUsedBytes() == null ? 0 : item.vramUsedBytes()));
                log.warn("[GPU KNOWN RESIDENT] node={} device={} worker={}",
                        item.nodeId(), item.deviceIndex(), item.knownWorker());
            } catch (Exception ex) {  // noqa: BLE001 - 告警失败不影响调度
                log.warn("[GPU KNOWN RESIDENT] event failed node={}: {}", item.nodeId(), ex.getMessage());
            }
        }
    }
}
