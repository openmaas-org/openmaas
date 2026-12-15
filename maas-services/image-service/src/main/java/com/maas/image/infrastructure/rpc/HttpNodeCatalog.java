/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.port.NodeCatalog;
import com.maas.image.app.service.BuildDispatchPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** 通过 node-service 内部接口获取在线节点（缓存数秒，失败降级为空）。分层：infrastructure/rpc。 */
@Component
public class HttpNodeCatalog implements NodeCatalog {

    private static final Logger log = LoggerFactory.getLogger(HttpNodeCatalog.class);

    private static final long CACHE_MILLIS = 5_000L;

    private final RestClient client;
    private final String baseUrl;
    private final String internalToken;
    private final ObjectMapper objectMapper;

    private volatile List<BuildDispatchPolicy.NodeInfo> cache = List.of();
    private volatile long cacheAt = 0L;

    public HttpNodeCatalog(@Value("${maas.image.build.node-catalog-url:http://node-service:8091}") String baseUrl,
                           @Value("${maas.internal-token:}") String internalToken,
                           ObjectMapper objectMapper) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/$", "");
        this.internalToken = internalToken == null ? "" : internalToken;
        this.objectMapper = objectMapper;
        this.client = this.baseUrl.isBlank() ? null
                : RestClient.builder().baseUrl(this.baseUrl).build();
    }

    @Override
    public List<BuildDispatchPolicy.NodeInfo> onlineNodes() {
        long now = System.currentTimeMillis();
        if (now - cacheAt < CACHE_MILLIS) {
            return cache;
        }
        if (client == null) {
            return List.of();
        }
        try {
            String body = client.get()
                    .uri("/internal/node-jobs/candidates?count=200")
                    .header("X-Internal-Token", internalToken)
                    .header(HttpHeaders.ACCEPT, "application/json")
                    .retrieve()
                    .body(String.class);
            List<BuildDispatchPolicy.NodeInfo> nodes = parse(body);
            cache = nodes;
            cacheAt = now;
            return nodes;
        } catch (Exception ex) {  // noqa: BLE001 - 目录不可用时降级（不阻塞派发）
            log.warn("[IMAGE DISPATCH] node catalog unavailable: {}", ex.getMessage());
            cache = List.of();
            cacheAt = now;
            return List.of();
        }
    }

    private List<BuildDispatchPolicy.NodeInfo> parse(String body) throws Exception {
        List<BuildDispatchPolicy.NodeInfo> nodes = new ArrayList<>();
        if (body == null || body.isBlank()) {
            return nodes;
        }
        JsonNode data = objectMapper.readTree(body).path("data");
        if (!data.isArray()) {
            return nodes;
        }
        for (JsonNode n : data) {
            String nodeId = n.path("nodeId").asText(null);
            if (nodeId == null) {
                continue;
            }
            nodes.add(new BuildDispatchPolicy.NodeInfo(
                    nodeId,
                    n.path("vendor").asText(null),
                    n.path("architecture").asText(null),
                    weight(n),
                    false));   // busy 由 image-service 依据 running 构建填充
        }
        return nodes;
    }

    /** 算力权重：优先加速器（数量+显存），其次 CPU 核数与内存。 */
    private long weight(JsonNode n) {
        long gpu = 0L;
        int gpuCount = n.path("gpuCount").asInt(0);
        if (gpuCount > 0) {
            gpu = 1_000_000L + n.path("gpuMemoryMiB").asLong(0);
        }
        return gpu + n.path("cpuCores").asLong(0) * 100L + n.path("memoryMiB").asLong(0) / 16L;
    }
}
