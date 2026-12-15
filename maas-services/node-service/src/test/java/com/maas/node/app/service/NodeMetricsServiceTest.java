/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.domain.repository.NodeRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 心跳聚合指标渲染。 */
class NodeMetricsServiceTest {

    @Test
    void rendersWorkerAndGpuSamplesWithNodeLabel() {
        var service = new NodeMetricsService(
                Mockito.mock(NodeRepository.class), Mockito.mock(NodeComponentRepository.class));
        service.record("node-1", List.of(
                Map.of("name", "maas_worker_model_state",
                        "labels", Map.of("worker_id", "w1"), "value", 2.0),
                Map.of("name", "maas_node_gtt_used_bytes",
                        "labels", Map.of(), "value", 123.0)));

        String text = service.render();

        assertTrue(text.contains("maas_worker_model_state{node_id=\"node-1\",worker_id=\"w1\"} 2.0"));
        assertTrue(text.contains("maas_node_gtt_used_bytes{node_id=\"node-1\"} 123.0"));
    }
}
