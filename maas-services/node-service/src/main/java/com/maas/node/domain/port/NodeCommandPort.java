/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.port;

import com.maas.common.runtime.ws.WsPayloads;

/**
 * 节点指令出站端口（下发 NODE_CMD）。
 *
 * <p>分层：domain 定义端口，adapter/ws 提供 WebSocket 实现。</p>
 */
public interface NodeCommandPort {

    /**
     * 下发指令。
     *
     * @param tenantId 租户 ID
     * @param nodeId   目标节点业务标识
     * @param payload  NODE_CMD 负载
     * @return 是否已发送（节点在线）
     */
    boolean send(long tenantId, String nodeId, WsPayloads.NodeCmd payload);
}
