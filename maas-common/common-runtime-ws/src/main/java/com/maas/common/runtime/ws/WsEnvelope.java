/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.runtime.ws;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * WS 消息信封。payload 保持为 JsonNode，由各组件按 type/component 解析为具体 payload。
 *
 * @see com.maas.common.runtime.ws.WsPayloads
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WsEnvelope(
        WsMessageType type,
        String msgId,
        String taskId,
        WsRuntimeType runtimeType,
        String nodeId,
        long tenantId,
        long timestamp,
        String traceId,
        JsonNode payload) {
}
