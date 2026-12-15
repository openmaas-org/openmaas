/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.maas.node.domain.entity.Node;
import com.maas.node.domain.entity.NodeComponent;
import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.domain.repository.NodeRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 节点/组件指标（Prometheus 文本导出，无额外依赖）。
 *
 * <p>在线节点数、状态分布、组件 up 为即时 gauge；部署/操作/命令执行结果为进程内 counter。</p>
 */
@Service
public class NodeMetricsService {

    private final NodeRepository nodeRepository;
    private final NodeComponentRepository componentRepository;

    /** 操作计数：key=动作名。 */
    private final Map<String, AtomicLong> actionCounters = new ConcurrentHashMap<>();
    /** 执行计数：key=succeeded|failed。 */
    private final Map<String, AtomicLong> execCounters = new ConcurrentHashMap<>();
    /** 心跳聚合的 GPU/worker 指标：nodeId -> samples。 */
    private final Map<String, List<Map<String, Object>>> nodeMetrics = new ConcurrentHashMap<>();

    public NodeMetricsService(NodeRepository nodeRepository, NodeComponentRepository componentRepository) {
        this.nodeRepository = nodeRepository;
        this.componentRepository = componentRepository;
    }

    /** 记录组件操作（deploy/start/stop/restart/upgrade/uninstall/config/rollback）。 */
    public void recordAction(String action) {
        actionCounters.computeIfAbsent(action == null ? "unknown" : action, k -> new AtomicLong())
                .incrementAndGet();
    }

    /** 记录容器命令/终端执行结果。 */
    public void recordExec(boolean succeeded) {
        execCounters.computeIfAbsent(succeeded ? "succeeded" : "failed", k -> new AtomicLong())
                .incrementAndGet();
    }

    /** 记录节点心跳携带的 GPU/worker 指标样本。 */
    public void record(String nodeId, List<Map<String, Object>> metrics) {
        if (nodeId == null) return;
        if (metrics == null) {
            nodeMetrics.remove(nodeId);
            return;
        }
        nodeMetrics.put(nodeId, List.copyOf(metrics));
    }

    /** 渲染 Prometheus 文本。 */
    public String render() {
        List<Node> nodes = nodeRepository.listAll();
        List<NodeComponent> components = componentRepository.listAll();
        StringBuilder sb = new StringBuilder();

        sb.append("# HELP nodes_total 节点总数\n# TYPE nodes_total gauge\n");
        sb.append("nodes_total ").append(nodes.size()).append('\n');
        Map<String, Integer> nodeStatus = new TreeMap<>();
        for (Node n : nodes) {
            nodeStatus.merge(n.getStatus() == null ? "unknown" : n.getStatus(), 1, Integer::sum);
        }
        sb.append("# HELP node_status_count 按状态聚合的节点数\n# TYPE node_status_count gauge\n");
        nodeStatus.forEach((st, c) -> sb.append("node_status_count{status=\"").append(st).append("\"} ").append(c).append('\n'));
        sb.append("# HELP nodes_online 在线节点数\n# TYPE nodes_online gauge\n");
        sb.append("nodes_online ").append(nodeStatus.getOrDefault(Node.STATUS_ONLINE, 0)).append('\n');

        sb.append("# HELP components_total 组件总数\n# TYPE components_total gauge\n");
        sb.append("components_total ").append(components.size()).append('\n');
        Map<String, Integer> compStatus = new TreeMap<>();
        for (NodeComponent c : components) {
            compStatus.merge(c.getStatus() == null ? "unknown" : c.getStatus(), 1, Integer::sum);
        }
        sb.append("# HELP component_status_count 按状态聚合的组件数\n# TYPE component_status_count gauge\n");
        compStatus.forEach((st, c) -> sb.append("component_status_count{status=\"").append(st).append("\"} ").append(c).append('\n'));

        sb.append("# HELP component_up 组件是否运行中（1=是）\n# TYPE component_up gauge\n");
        for (NodeComponent c : components) {
            int up = "running".equals(c.getStatus()) ? 1 : 0;
            sb.append("component_up{component_id=\"").append(esc(c.getComponentId()))
                    .append("\",node_id=\"").append(esc(c.getNodeId()))
                    .append("\",role=\"").append(esc(c.getRole())).append("\"} ").append(up).append('\n');
        }

        sb.append("# HELP component_action_total 组件操作计数\n# TYPE component_action_total counter\n");
        actionCounters.forEach((a, c) -> sb.append("component_action_total{action=\"").append(esc(a)).append("\"} ").append(c.get()).append('\n'));
        sb.append("# HELP component_exec_total 容器命令/终端执行计数\n# TYPE component_exec_total counter\n");
        execCounters.forEach((r, c) -> sb.append("component_exec_total{result=\"").append(r).append("\"} ").append(c.get()).append('\n'));
        renderNodeSamples(sb);
        return sb.toString();
    }

    private void renderNodeSamples(StringBuilder sb) {
        nodeMetrics.forEach((nodeId, samples) -> {
            for (Map<String, Object> sample : samples) {
                Object name = sample.get("name");
                Object value = sample.get("value");
                if (!(name instanceof String metric) || !(value instanceof Number number)) continue;
                sb.append(metric).append('{');
                sb.append("node_id=\"").append(esc(nodeId)).append('"');
                Object labels = sample.get("labels");
                if (labels instanceof Map<?, ?> map) {
                    map.forEach((k, v) -> sb.append(',').append(esc(String.valueOf(k)))
                            .append("=\"").append(esc(String.valueOf(v))).append('"'));
                }
                sb.append("} ").append(number.doubleValue()).append('\n');
            }
        });
    }

    private String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
