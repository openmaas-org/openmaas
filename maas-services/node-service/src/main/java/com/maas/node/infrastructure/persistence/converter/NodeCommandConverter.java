/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.converter;

import com.maas.node.domain.entity.NodeCommand;
import com.maas.node.infrastructure.persistence.po.NodeCommandPO;

/** 节点指令 PO ↔ 领域转换器。 */
public final class NodeCommandConverter {

    private NodeCommandConverter() {
    }

    /** PO → 领域。 */
    public static NodeCommand toDomain(NodeCommandPO po) {
        if (po == null) {
            return null;
        }
        NodeCommand c = new NodeCommand();
        c.setId(po.getId());
        c.setTenantId(po.getTenantId());
        c.setCommandId(po.getCommandId());
        c.setNodeId(po.getNodeId());
        c.setComponentId(po.getComponentId());
        c.setCommand(po.getCommand());
        c.setStatus(po.getStatus());
        c.setPayloadJson(po.getPayloadJson());
        c.setResultJson(po.getResultJson());
        c.setRequestedBy(po.getRequestedBy());
        c.setCreatedAt(po.getCreatedAt());
        c.setUpdatedAt(po.getUpdatedAt());
        return c;
    }

    /** 领域 → PO。 */
    public static NodeCommandPO toPo(NodeCommand c) {
        if (c == null) {
            return null;
        }
        NodeCommandPO po = new NodeCommandPO();
        po.setId(c.getId());
        po.setTenantId(c.getTenantId());
        po.setCommandId(c.getCommandId());
        po.setNodeId(c.getNodeId());
        po.setComponentId(c.getComponentId());
        po.setCommand(c.getCommand());
        po.setStatus(c.getStatus());
        po.setPayloadJson(c.getPayloadJson());
        po.setResultJson(c.getResultJson());
        po.setRequestedBy(c.getRequestedBy());
        po.setCreatedAt(c.getCreatedAt());
        po.setUpdatedAt(c.getUpdatedAt());
        return po;
    }
}
