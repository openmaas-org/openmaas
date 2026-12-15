/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.job;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.node.app.service.ComponentCatalogService;
import com.maas.node.app.service.NodeComponentService;
import com.maas.node.domain.entity.Node;
import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.domain.repository.NodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 内置组件自愈：在线节点缺失「必装」角色时自动补部署（幂等）。
 *
 * <p>必装角色由 {@code deploy/images/components.yaml} 的 {@code required: true} 声明；
 * 资源/卷/默认 env 复用 {@link NodeComponentService#presets()}。仅当该角色在节点上完全不存在时才部署，
 * 已存在（任意状态）交由组件状态机与用户处理，避免与手动操作冲突。</p>
 */
@Component
public class ComponentEnsureJob {

    private static final Logger log = LoggerFactory.getLogger(ComponentEnsureJob.class);

    private final NodeRepository nodeRepository;
    private final NodeComponentRepository componentRepository;
    private final ComponentCatalogService catalogService;
    private final NodeComponentService componentService;
    private final boolean enabled;
    private final String registryHost;

    public ComponentEnsureJob(NodeRepository nodeRepository, NodeComponentRepository componentRepository,
                              ComponentCatalogService catalogService, NodeComponentService componentService,
                              @Value("${maas.node.components.ensure.enabled:true}") boolean enabled,
                              @Value("${maas.node.registry-host:}") String registryHost) {
        this.nodeRepository = nodeRepository;
        this.componentRepository = componentRepository;
        this.catalogService = catalogService;
        this.componentService = componentService;
        this.enabled = enabled;
        this.registryHost = registryHost;
    }

    /** 周期巡检（默认 60s）。 */
    @Scheduled(fixedDelayString = "${maas.node.components.ensure.interval-ms:60000}")
    public void ensure() {
        if (!enabled) {
            return;
        }
        List<ComponentCatalogService.Item> required = catalogService.catalog(registryHost).stream()
                .filter(ComponentCatalogService.Item::required)
                .toList();
        if (required.isEmpty()) {
            return;
        }
        List<NodeComponentService.Preset> presets = componentService.presets();
        for (Node node : nodeRepository.listByStatus(Node.STATUS_ONLINE)) {
            for (ComponentCatalogService.Item item : required) {
                // 已存在或曾被用户删除（含逻辑删除）→ 不自愈重建
                if (componentRepository.roleExistsIncludingDeleted(node.getNodeId(), item.role())) {
                    continue;
                }
                ComponentCatalogService.Item it = item;
                var preset = presets.stream().filter(p -> it.role().equals(p.role())).findFirst().orElse(null);
                String name = it.role() + "-" + stableSuffix(node.getNodeId());
                var cmd = new NodeComponentService.DeployCmd(it.role(), name, it.repository(), it.defaultTag(), 1,
                        preset == null ? Map.of() : preset.env(), null,
                        preset == null ? null : toResources(preset.resources()),
                        preset == null ? List.of() : preset.volumes(), "unless-stopped", "INFO", null, false);
                try {
                    componentService.deploy(node.getNodeId(), cmd);
                    log.info("[COMPONENT ENSURE] deployed required role={} node={} name={}",
                            it.role(), node.getNodeId(), name);
                } catch (Exception ex) {  // noqa: BLE001
                    log.warn("[COMPONENT ENSURE] deploy failed role={} node={}: {}",
                            it.role(), node.getNodeId(), ex.getMessage());
                }
            }
        }
    }

    /** 由 nodeId 稳定派生的 4 位小写十六进制后缀（幂等，重建不变名）。 */
    private static String stableSuffix(String nodeId) {
        int h = nodeId == null ? 0 : nodeId.hashCode();
        String hex = Integer.toHexString(h);
        return ("0000" + hex).substring(hex.length());
    }

    private static WsPayloads.ComponentResources toResources(Map<String, Object> m) {
        if (m == null || m.isEmpty()) {
            return null;
        }
        Double cpu = m.get("cpu") == null ? null : Double.valueOf(String.valueOf(m.get("cpu")));
        Long memory = m.get("memoryMib") == null ? null : Long.valueOf(String.valueOf(m.get("memoryMib")));
        Integer gpu = m.get("gpuCount") == null ? null : Integer.valueOf(String.valueOf(m.get("gpuCount")));
        return new WsPayloads.ComponentResources(cpu, memory, gpu, null);
    }
}
