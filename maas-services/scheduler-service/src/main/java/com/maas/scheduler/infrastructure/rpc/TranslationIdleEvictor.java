/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

/**
 * translation-llm-worker 空闲模型驱逐客户端。
 *
 * <p>只卸载空闲模型；有在途请求/加载时由 worker 拒绝。GPU Governor 负责决定何时调用。</p>
 */
@Component
public class TranslationIdleEvictor {

    private static final Logger log = LoggerFactory.getLogger(TranslationIdleEvictor.class);

    private final RestClient client;
    private final ObjectMapper mapper;

    public TranslationIdleEvictor(
            @Value("${maas.gpu.eviction.translation-uri:http://translation-llm-worker:8000}")
            String translationUri,
            ObjectMapper mapper) {
        this.client = RestClient.builder().baseUrl(translationUri).build();
        this.mapper = mapper;
    }

    /**
     * 尝试卸载 translation 的空闲模型。
     *
     * @return 是否至少卸载一个模型
     */
    public boolean evictIdle() {
        List<String> idle = idleModels();
        if (idle.isEmpty()) {
            return false;
        }
        try {
            String raw = client.post().uri("/admin/unload")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(java.util.Map.of("model", "all", "reason", "gpu_admission"))
                    .retrieve().body(String.class);
            JsonNode root = mapper.readTree(raw == null ? "{}" : raw);
            boolean unloaded = false;
            for (JsonNode item : root.path("results")) {
                unloaded |= item.path("unloaded").asBoolean(false);
            }
            if (unloaded) {
                log.info("[GPU EVICT] translation idle models={} reason=gpu_admission", idle);
            }
            return unloaded;
        } catch (Exception ex) {
            log.warn("[GPU EVICT] translation unload failed: {}", ex.getMessage());
            return false;
        }
    }

    private List<String> idleModels() {
        try {
            String raw = client.get().uri("/admin/state").retrieve().body(String.class);
            JsonNode root = mapper.readTree(raw == null ? "{}" : raw);
            List<String> idle = new ArrayList<>();
            for (JsonNode item : root.path("models")) {
                if (item.path("modelLoaded").asBoolean(false)
                        && !item.path("loading").asBoolean(false)
                        && item.path("inflightRequests").asInt(0) == 0) {
                    idle.add(item.path("modelId").asText(""));
                }
            }
            return idle;
        } catch (Exception ex) {
            log.debug("[GPU EVICT] translation state unavailable: {}", ex.getMessage());
            return List.of();
        }
    }
}
