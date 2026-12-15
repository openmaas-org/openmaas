/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.training.adapter.web.dto.TrainerRecipeResponse;
import com.maas.training.app.port.TrainerCatalog;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 训练配方清单查询（供前端创建/编辑）。分层：app/service。 */
@Service
public class TrainerCatalogQueryService {

    private final TrainerCatalog trainerCatalog;
    private final ObjectMapper objectMapper;

    public TrainerCatalogQueryService(TrainerCatalog trainerCatalog, ObjectMapper objectMapper) {
        this.trainerCatalog = trainerCatalog;
        this.objectMapper = objectMapper;
    }

    /** 全部配方。 */
    public List<TrainerRecipeResponse> list() {
        List<TrainerRecipeResponse> list = new ArrayList<>();
        for (JsonNode t : trainerCatalog.trainers()) {
            list.add(new TrainerRecipeResponse(
                    t.path("id").asText(null),
                    t.path("display_name").asText(null),
                    t.path("framework").asText(null),
                    strings(t.path("methods")),
                    strings(t.path("parallelism")),
                    strings(t.path("precision")),
                    t.path("support_level").isObject() ? toMap(t.path("support_level")) : Map.of(),
                    images(t.path("images")),
                    strings(t.path("known_limits")),
                    t.path("notes").asText(null),
                    hyperparams(t.path("hyperparams")),
                    capabilities(t)));
        }
        return list;
    }

    /** 能力聚合（以 trainers.yaml 既有字段为单一事实源，避免重复维护漂移）。 */
    private Map<String, Object> capabilities(JsonNode t) {
        Map<String, Object> caps = new java.util.LinkedHashMap<>();
        caps.put("methods", strings(t.path("methods")));
        caps.put("accelerators", strings(t.path("requirements").path("vendor")));
        caps.put("modelFormats", strings(t.path("inputs").path("model").path("formats")));
        caps.put("dataFormats", strings(t.path("inputs").path("dataset").path("formats")));
        caps.put("backends", backends(t.path("requirements").path("vendor")));
        caps.put("parallelism", strings(t.path("parallelism")));
        caps.put("precision", strings(t.path("precision")));
        caps.put("taskTypes", strings(t.path("task_types")));
        java.util.LinkedHashSet<String> modalities = new java.util.LinkedHashSet<>();
        modalities.addAll(strings(t.path("inputs").path("model").path("modalities")));
        modalities.addAll(strings(t.path("inputs").path("dataset").path("modalities")));
        caps.put("modalities", new ArrayList<>(modalities));
        caps.put("control", control(t.path("control")));
        return caps;
    }

    /** 控制能力（trainers.yaml control 节点原样聚合为布尔/文本）。 */
    private Map<String, Object> control(JsonNode node) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        for (String key : List.of("level", "cancel", "pause", "saveCheckpoint",
                "periodicCheckpoint", "resume", "dynamicLr", "notes")) {
            JsonNode v = node.path(key);
            if (v.isBoolean()) {
                out.put(key, v.asBoolean());
            } else if (v.isTextual()) {
                out.put(key, v.asText());
            }
        }
        return out;
    }

    /** 由 vendor 集合推导后端：含 cpu → cpu；含任一非 cpu → gpu。 */
    private List<String> backends(JsonNode vendor) {
        List<String> vendors = strings(vendor);
        List<String> out = new ArrayList<>();
        if (vendors.contains("cpu")) {
            out.add("cpu");
        }
        if (vendors.stream().anyMatch(v -> !"cpu".equals(v))) {
            out.add("gpu");
        }
        return out;
    }

    /** 超参 schema（原样透出 trainers.yaml 的 hyperparams 节点）。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> hyperparams(JsonNode node) {
        if (node == null || !node.isObject() || node.isEmpty()) {
            return Map.of();
        }
        return objectMapper.convertValue(node, Map.class);
    }

    private List<String> strings(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node.isArray()) {
            node.forEach(n -> list.add(n.asText()));
        }
        return list;
    }

    private Map<String, String> images(JsonNode node) {
        Map<String, String> map = new java.util.LinkedHashMap<>();
        if (node.isObject()) {
            node.fields().forEachRemaining(e -> map.put(e.getKey(), e.getValue().path("image").asText("")));
        }
        return map;
    }

    private Map<String, Object> toMap(JsonNode node) {
        Map<String, Object> map = new HashMap<>();
        node.fields().forEachRemaining(e -> map.put(e.getKey(), e.getValue().asText()));
        return map;
    }
}
