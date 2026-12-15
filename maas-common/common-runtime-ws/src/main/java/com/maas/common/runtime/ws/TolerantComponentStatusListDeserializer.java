/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.runtime.ws;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * 组件状态列表的容错反序列化：逐条解析，单条畸形/未知字段仅跳过并告警，不影响其余组件与整条心跳。
 *
 * <p>目的：节点上报的组件可能来自新版本 agent（新增角色/字段）或异常容器；控制面应尽量接纳，
 * 避免“一条坏组件导致整个心跳被丢弃 → 节点误离线”。</p>
 */
public class TolerantComponentStatusListDeserializer
        extends JsonDeserializer<List<WsPayloads.ComponentStatus>> {

    private static final Logger log = LoggerFactory.getLogger(TolerantComponentStatusListDeserializer.class);

    /** 累计被跳过的畸形组件数（供控制面暴露指标，进程级只增）。 */
    private static final LongAdder SKIPPED = new LongAdder();

    /** 已跳过的畸形组件总数。 */
    public static long skippedTotal() {
        return SKIPPED.sum();
    }

    @Override
    public List<WsPayloads.ComponentStatus> deserialize(JsonParser parser, DeserializationContext context)
            throws IOException {
        JsonNode node = parser.readValueAsTree();
        List<WsPayloads.ComponentStatus> out = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return out;
        }
        ObjectMapper mapper = (ObjectMapper) parser.getCodec();
        for (JsonNode item : node) {
            try {
                out.add(mapper.treeToValue(item, WsPayloads.ComponentStatus.class));
            } catch (Exception ex) {  // noqa: BLE001
                SKIPPED.increment();
                log.warn("[WS COMPONENT] skip malformed component componentId={} role={}: {}",
                        item.path("componentId").asText("?"), item.path("role").asText("?"), ex.getMessage());
            }
        }
        return out;
    }
}
