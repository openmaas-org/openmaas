/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web;

import com.maas.node.app.service.NodeMetricsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 节点/组件 Prometheus 指标导出（内部网络，建议仅监控网段可访问）。 */
@RestController
@RequestMapping("/internal/nodes")
public class NodeMetricsController {

    private final NodeMetricsService metricsService;

    public NodeMetricsController(NodeMetricsService metricsService) {
        this.metricsService = metricsService;
    }

    /** Prometheus 文本格式。 */
    @GetMapping(value = "/metrics", produces = "text/plain;version=0.0.4;charset=utf-8")
    public String metrics() {
        return metricsService.render();
    }
}
