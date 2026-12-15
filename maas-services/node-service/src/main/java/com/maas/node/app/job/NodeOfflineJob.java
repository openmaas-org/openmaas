/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.job;

import com.maas.node.app.service.NodeRegistryService;
import com.maas.node.infrastructure.rpc.TrainingOfflineNotifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 节点离线巡检：周期将超过阈值未心跳的在线节点置为离线。
 *
 * <p>分层：app/job。</p>
 */
@Component
public class NodeOfflineJob {

    private final NodeRegistryService registryService;
    private final TrainingOfflineNotifier offlineNotifier;
    private final int offlineSeconds;
    private final int gcDays;
    private final boolean autoDecommission;

    public NodeOfflineJob(NodeRegistryService registryService,
                          TrainingOfflineNotifier offlineNotifier,
                          @Value("${maas.node.offline-seconds:60}") int offlineSeconds,
                          @Value("${maas.node.offline-decommission-days:7}") int gcDays,
                          @Value("${maas.node.auto-decommission:false}") boolean autoDecommission) {
        this.registryService = registryService;
        this.offlineNotifier = offlineNotifier;
        this.offlineSeconds = offlineSeconds;
        this.gcDays = gcDays;
        this.autoDecommission = autoDecommission;
    }

    /** 周期巡检：离线判定 + 离线 GC + 孤儿组件清理。 */
    @Scheduled(fixedDelayString = "${maas.node.offline-scan-ms:30000}")
    public void scan() {
        offlineNotifier.notifyOffline(registryService.listHeartbeatTimedOut(offlineSeconds));   // P4：先收集再通知
        registryService.markOffline(offlineSeconds);
        registryService.gcOffline(gcDays, autoDecommission);
    }
}
