/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.converter;

import com.maas.node.domain.entity.Node;
import com.maas.node.infrastructure.persistence.po.NodePO;

/**
 * 节点实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class NodeConverter {

    private NodeConverter() {
    }

    /** PO → 领域实体。 */
    public static Node toDomain(NodePO po) {
        if (po == null) {
            return null;
        }
        Node node = new Node();
        node.setId(po.getId());
        node.setTenantId(po.getTenantId());
        node.setNodeId(po.getNodeId());
        node.setHostname(po.getHostname());
        node.setIpAddress(po.getIpAddress());
        node.setStatus(po.getStatus());
        node.setAgentVersion(po.getAgentVersion());
        node.setAgentImage(po.getAgentImage());
        node.setAgentDigest(po.getAgentDigest());
        node.setAgentUpdatedAt(po.getAgentUpdatedAt());
        node.setVendor(po.getVendor());
        node.setEnvJson(po.getEnvJson());
        node.setCapabilityJson(po.getCapabilityJson());
        node.setComponentCount(po.getComponentCount() == null ? 0 : po.getComponentCount());
        node.setGpuCount(po.getGpuCount() == null ? 0 : po.getGpuCount());
        node.setDisabled(Boolean.TRUE.equals(po.getDisabled()));
        node.setTokenHash(po.getTokenHash());
        node.setLastHeartbeatAt(po.getLastHeartbeatAt());
        node.setRegisteredAt(po.getRegisteredAt());
        node.setCreatedAt(po.getCreatedAt());
        node.setUpdatedAt(po.getUpdatedAt());
        node.setVersion(po.getVersion());
        return node;
    }

    /** 领域实体 → PO。 */
    public static NodePO toPo(Node node) {
        if (node == null) {
            return null;
        }
        NodePO po = new NodePO();
        po.setId(node.getId());
        po.setTenantId(node.getTenantId());
        po.setNodeId(node.getNodeId());
        po.setHostname(node.getHostname());
        po.setIpAddress(node.getIpAddress());
        po.setStatus(node.getStatus());
        po.setAgentVersion(node.getAgentVersion());
        po.setAgentImage(node.getAgentImage());
        po.setAgentDigest(node.getAgentDigest());
        po.setAgentUpdatedAt(node.getAgentUpdatedAt());
        po.setVendor(node.getVendor());
        po.setEnvJson(node.getEnvJson());
        po.setCapabilityJson(node.getCapabilityJson());
        po.setComponentCount(node.getComponentCount());
        po.setGpuCount(node.getGpuCount());
        po.setDisabled(node.isDisabled());
        po.setTokenHash(node.getTokenHash());
        po.setLastHeartbeatAt(node.getLastHeartbeatAt());
        po.setRegisteredAt(node.getRegisteredAt());
        po.setCreatedAt(node.getCreatedAt());
        po.setUpdatedAt(node.getUpdatedAt());
        po.setVersion(node.getVersion());
        return po;
    }
}
