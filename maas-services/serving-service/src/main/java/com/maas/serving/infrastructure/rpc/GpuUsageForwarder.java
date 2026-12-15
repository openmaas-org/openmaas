/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.rpc;

import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * 转发 NODE_STATUS.tasks 到 scheduler-service 内部摄入接口（M1 GPU 可见性）。
 *
 * <p>分层：infrastructure。失败仅告警，不影响 serving hub。</p>
 */
@Component
public class GpuUsageForwarder {

    private static final Logger log = LoggerFactory.getLogger(GpuUsageForwarder.class);

    private final RestClient client;

    public GpuUsageForwarder(
            @Value("${maas.gpu.scheduler-uri:http://scheduler-service:8088}") String schedulerUri) {
        this.client = RestClient.builder().baseUrl(schedulerUri).build();
    }

    /**
     * 转发节点任务占用。
     *
     * @param nodeId      节点 ID
     * @param runtimeType 运行时类型（wire）
     * @param tasks       任务占用
     */
    public void forward(String nodeId, String runtimeType, List<WsPayloads.GpuTaskUsage> tasks) {
        try {
            client.post().uri("/internal/gpu/node-status")
                    .body(Map.of("nodeId", nodeId, "runtimeType", runtimeType,
                            "tasks", tasks == null ? List.of() : tasks))
                    .retrieve().toBodilessEntity();
        } catch (Exception ex) {  // noqa: BLE001 - 转发失败不影响 hub
            log.warn("[GPU FORWARD] failed nodeId={} runtimeType={}: {}", nodeId, runtimeType,
                    ex.getMessage());
        }
    }
}
