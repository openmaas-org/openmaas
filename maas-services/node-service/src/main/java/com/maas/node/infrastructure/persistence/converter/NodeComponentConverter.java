/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.converter;

import com.maas.node.domain.entity.NodeComponent;
import com.maas.node.infrastructure.persistence.po.NodeComponentPO;

/** 组件实例 PO ↔ 领域转换器。 */
public final class NodeComponentConverter {

    private NodeComponentConverter() {
    }

    /** PO → 领域。 */
    public static NodeComponent toDomain(NodeComponentPO po) {
        if (po == null) {
            return null;
        }
        NodeComponent c = new NodeComponent();
        c.setId(po.getId());
        c.setTenantId(po.getTenantId());
        c.setComponentId(po.getComponentId());
        c.setNodeId(po.getNodeId());
        c.setRole(po.getRole());
        c.setName(po.getName());
        c.setStatus(po.getStatus());
        c.setImage(po.getImage());
        c.setTag(po.getTag());
        c.setPrevImage(po.getPrevImage());
        c.setPrevTag(po.getPrevTag());
        c.setVolumesJson(po.getVolumesJson());
        c.setRestartPolicy(po.getRestartPolicy());
        c.setImageDigest(po.getImageDigest());
        c.setImagePlatform(po.getImagePlatform());
        c.setLastStartedAt(po.getLastStartedAt());
        c.setArchivedAt(po.getArchivedAt());
        c.setHealth(po.getHealth());
        c.setReplicas(po.getReplicas() == null ? 1 : po.getReplicas());
        c.setPortsJson(po.getPortsJson());
        c.setResourcesJson(po.getResourcesJson());
        c.setEnvJson(po.getEnvJson());
        c.setContainerId(po.getContainerId());
        c.setLogLevel(po.getLogLevel());
        c.setErrorMessage(po.getErrorMessage());
        c.setDeployedAt(po.getDeployedAt());
        c.setCreatedAt(po.getCreatedAt());
        c.setUpdatedAt(po.getUpdatedAt());
        c.setVersion(po.getVersion());
        c.setPrivileged(po.getPrivileged());
        return c;
    }

    /** 领域 → PO。 */
    public static NodeComponentPO toPo(NodeComponent c) {
        if (c == null) {
            return null;
        }
        NodeComponentPO po = new NodeComponentPO();
        po.setId(c.getId());
        po.setTenantId(c.getTenantId());
        po.setComponentId(c.getComponentId());
        po.setNodeId(c.getNodeId());
        po.setRole(c.getRole());
        po.setName(c.getName());
        po.setStatus(c.getStatus());
        po.setImage(c.getImage());
        po.setTag(c.getTag());
        po.setPrevImage(c.getPrevImage());
        po.setPrevTag(c.getPrevTag());
        po.setVolumesJson(c.getVolumesJson());
        po.setRestartPolicy(c.getRestartPolicy());
        po.setImageDigest(c.getImageDigest());
        po.setImagePlatform(c.getImagePlatform());
        po.setLastStartedAt(c.getLastStartedAt());
        po.setArchivedAt(c.getArchivedAt());
        po.setHealth(c.getHealth());
        po.setReplicas(c.getReplicas());
        po.setPortsJson(c.getPortsJson());
        po.setResourcesJson(c.getResourcesJson());
        po.setEnvJson(c.getEnvJson());
        po.setContainerId(c.getContainerId());
        po.setLogLevel(c.getLogLevel());
        po.setErrorMessage(c.getErrorMessage());
        po.setDeployedAt(c.getDeployedAt());
        po.setCreatedAt(c.getCreatedAt());
        po.setUpdatedAt(c.getUpdatedAt());
        po.setVersion(c.getVersion());
        po.setPrivileged(c.getPrivileged());
        return po;
    }
}
