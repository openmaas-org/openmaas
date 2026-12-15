/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsRuntimeType;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * WS 信封编解码与构造。
 *
 * <p>分层：adapter/ws。复用 common-runtime-ws 的协议模型，与
 * {@code docs/protocol/ws-message-schema.json} 对齐。</p>
 */
@Component
public class WsEnvelopeCodec {

    private final ObjectMapper objectMapper;

    public WsEnvelopeCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 解析入站帧。
     *
     * @param json 原始 JSON
     * @return 信封
     * @throws JsonProcessingException 非法 JSON
     */
    public WsEnvelope decode(String json) throws JsonProcessingException {
        return objectMapper.readValue(json, WsEnvelope.class);
    }

    /**
     * 序列化出站帧。
     *
     * @param envelope 信封
     * @return JSON
     * @throws JsonProcessingException 序列化失败
     */
    public String encode(WsEnvelope envelope) throws JsonProcessingException {
        return objectMapper.writeValueAsString(envelope);
    }

    /**
     * 构造上行信封（自动填充 msgId 与时间戳）。
     *
     * @param type        消息类型
     * @param runtimeType 运行时类型
     * @param nodeId      节点 ID
     * @param tenantId    租户 ID
     * @param taskId      任务 ID，可空
     * @param traceId     链路 ID，可空
     * @param payload     负载对象，可空
     * @return 信封
     */
    public WsEnvelope build(WsMessageType type, WsRuntimeType runtimeType, String nodeId,
                            long tenantId, String taskId, String traceId, Object payload) {
        JsonNode payloadNode = payload == null ? null : objectMapper.valueToTree(payload);
        return new WsEnvelope(type, UUID.randomUUID().toString(), taskId, runtimeType, nodeId,
                tenantId, System.currentTimeMillis(), traceId, payloadNode);
    }
}
