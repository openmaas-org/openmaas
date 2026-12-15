/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.domain.entity.CompressionPlanEdge;
import com.maas.compress.domain.entity.CompressionPlanStep;
import com.maas.compress.domain.vo.CompressMethod;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Plan 编译器/校验器：支持单根 DAG 与 always/on_success/on_failure 条件边。 */
@Component
public class CompressionPlanCompiler {

    private static final Set<String> STEP_TYPES =
            Set.of("TRANSFORM", "EVALUATE", "GATE", "REGISTER");
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 校验创建请求。 */
    public void validateDefinition(CompressionPlanCreateRequest request) {
        Map<String, StepDef> byKey = new HashMap<>();
        for (CompressionPlanCreateRequest.Step step : request.steps()) {
            if (byKey.putIfAbsent(step.stepKey(), new StepDef(step.stepType(),
                    step.params() == null ? Map.of() : step.params())) != null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "重复步骤键: " + step.stepKey());
            }
            validateStep(step.stepKey(), step.stepType(), step.subtype());
        }
        List<Edge> edges = request.edges() == null || request.edges().isEmpty()
                ? linear(request.steps()) : request.edges().stream()
                .map(e -> new Edge(e.fromStepKey(), e.toStepKey(), e.condition())).toList();
        validateGraph(byKey, edges);
    }

    /** 运行前校验。 */
    public void validateForRun(List<CompressionPlanStep> steps, List<CompressionPlanEdge> edges) {
        if (steps.isEmpty()) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "Plan 没有可执行步骤");
        }
        Map<String, StepDef> byKey = new HashMap<>();
        Map<Long, String> keyById = new HashMap<>();
        for (CompressionPlanStep step : steps) {
            byKey.put(step.stepKey(), new StepDef(step.stepType(), params(step.paramsJson())));
            keyById.put(step.id(), step.stepKey());
            validateStep(step.stepKey(), step.stepType(), step.subtype());
        }
        List<Edge> resolved = new ArrayList<>();
        for (CompressionPlanEdge edge : edges) {
            String from = keyById.get(edge.fromStepId());
            String to = keyById.get(edge.toStepId());
            if (from == null || to == null) {
                throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "依赖边引用不存在步骤");
            }
            resolved.add(new Edge(from, to, edge.condition()));
        }
        validateGraph(byKey, resolved);
    }

    private void validateStep(String key, String type, String subtype) {
        String normalized = type == null ? "" : type.trim().toUpperCase();
        if (!STEP_TYPES.contains(normalized)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "非法步骤类型: " + type + " (" + key + ")");
        }
        if ("TRANSFORM".equals(normalized)) {
            try {
                CompressMethod method = CompressMethod.fromWire(subtype);
                if (method == CompressMethod.DISTILL) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "DISTILL 暂未开放");
                }
            } catch (BizException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new BizException(ErrorCode.INVALID_PARAM, "非法压缩方法: " + subtype);
            }
        }
    }

    private void validateGraph(Map<String, StepDef> steps, List<Edge> edges) {
        if (steps.isEmpty()) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "Plan 没有步骤");
        }
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, List<String>> children = new HashMap<>();
        Map<String, List<String>> predecessors = new HashMap<>();
        for (String key : steps.keySet()) {
            indegree.put(key, 0);
        }
        Set<String> seen = new HashSet<>();
        for (Edge edge : edges) {
            if (!steps.containsKey(edge.from()) || !steps.containsKey(edge.to())) {
                throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID,
                        "依赖边引用不存在步骤: " + edge.from() + " -> " + edge.to());
            }
            if (edge.from().equals(edge.to())) {
                throw new BizException(ErrorCode.INVALID_PARAM, "步骤不能依赖自身: " + edge.from());
            }
            if (!seen.add(edge.from() + "->" + edge.to())) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "重复依赖边: " + edge.from() + " -> " + edge.to());
            }
            if (!CompressionStepPorts.compatible(steps.get(edge.from()).type(),
                    steps.get(edge.to()).type())) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "端口类型不兼容: " + edge.from() + " -> " + edge.to());
            }
            String condition = edge.condition() == null ? "always" : edge.condition().toLowerCase();
            if (!"always".equals(condition) && !"on_success".equals(condition)
                    && !"on_failure".equals(condition) && !"on_fail".equals(condition)) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "非法条件边: " + condition + " (" + edge.from() + " -> " + edge.to() + ")");
            }
            indegree.put(edge.to(), indegree.get(edge.to()) + 1);
            children.computeIfAbsent(edge.from(), k -> new ArrayList<>()).add(edge.to());
            predecessors.computeIfAbsent(edge.to(), k -> new ArrayList<>()).add(edge.from());
        }
        List<String> roots = indegree.entrySet().stream().filter(e -> e.getValue() == 0)
                .map(Map.Entry::getKey).toList();
        if (roots.size() != 1) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "Plan 必须且只能有一个入口步骤");
        }
        String root = roots.get(0);
        if (!"TRANSFORM".equalsIgnoreCase(normalizeType(steps.get(root).type()))) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "入口步骤必须是 TRANSFORM");
        }
        for (Map.Entry<String, StepDef> entry : steps.entrySet()) {
            validateInputs(entry.getKey(), normalizeType(entry.getValue().type()),
                    indegree.get(entry.getKey()), entry.getValue().params(),
                    predecessors.getOrDefault(entry.getKey(), List.of()));
        }
        // 环检测 + 可达性
        Map<String, Integer> work = new HashMap<>(indegree);
        ArrayDeque<String> queue = new ArrayDeque<>();
        roots.forEach(queue::add);
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            String key = queue.removeFirst();
            visited.add(key);
            for (String child : children.getOrDefault(key, List.of())) {
                work.put(child, work.get(child) - 1);
                if (work.get(child) == 0) {
                    queue.addLast(child);
                }
            }
        }
        if (visited.size() != steps.size()) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "Plan 存在环或不可达步骤");
        }
    }

    private void validateInputs(String key, String type, int indegree, Map<String, Object> params,
                                List<String> predecessors) {
        if (!isBlank(params.get("sourceStepKey"))
                && !predecessors.contains(String.valueOf(params.get("sourceStepKey")))) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "sourceStepKey 必须是直接前驱: " + key);
        }
        if ("TRANSFORM".equals(type)) {
            if (indegree > 1 && isBlank(params.get("sourceStepKey"))) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "TRANSFORM 多前驱时必须指定 sourceStepKey: " + key);
            }
        } else if ("EVALUATE".equals(type) || "GATE".equals(type)) {
            if (indegree != 1) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        type + " 必须且只能有一个前驱: " + key);
            }
        } else if ("REGISTER".equals(type)) {
            if (indegree < 1) {
                throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "REGISTER 至少需要一个前驱: " + key);
            }
            if (indegree > 1 && isBlank(params.get("sourceStepKey"))) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "REGISTER 多前驱时必须指定 sourceStepKey: " + key);
            }
            if (indegree > 1 && !predecessors.contains(String.valueOf(params.get("sourceStepKey")))) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "REGISTER sourceStepKey 必须是直接前驱: " + key);
            }
        }
    }

    private List<Edge> linear(List<CompressionPlanCreateRequest.Step> steps) {
        List<Edge> edges = new ArrayList<>();
        for (int i = 1; i < steps.size(); i++) {
            edges.add(new Edge(steps.get(i - 1).stepKey(), steps.get(i).stepKey(), "always"));
        }
        return edges;
    }

    private Map<String, Object> params(String json) {
        try {
            JsonNode node = objectMapper.readTree(json == null || json.isBlank() ? "{}" : json);
            return objectMapper.convertValue(node, Map.class);
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private static String normalizeType(String type) {
        return type == null ? "" : type.trim().toUpperCase();
    }

    private static boolean isBlank(Object value) {
        return value == null || String.valueOf(value).isBlank();
    }

    private record StepDef(String type, Map<String, Object> params) {
    }

    private record Edge(String from, String to, String condition) {
    }
}
