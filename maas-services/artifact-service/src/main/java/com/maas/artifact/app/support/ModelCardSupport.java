/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Model Card / 评测摘要校验（发布门禁用）。
 *
 * <p>分层：app/support。仅做纯校验，不依赖领域状态。</p>
 */
public final class ModelCardSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_FIELD_LENGTH = 4000;
    private static final List<String> REQUIRED_FIELDS = List.of(
            "intendedUse", "outOfScope", "trainingData", "limitations", "license");
    private static final List<String> TEXT_FIELDS = List.of(
            "intendedUse", "outOfScope", "trainingData", "limitations");
    private static final Set<String> PLACEHOLDER_VALUES = Set.of(
            "无", "暂无", "待补充", "待定", "未知", "不适用", "测试", "测试用", "示例",
            "同上", "略", "空", "none", "n/a", "na", "tbd", "todo", "test", "testing",
            "asdf", "xxx", "null", "nil", "placeholder", "sample", "example");

    private ModelCardSupport() {
    }

    /**
     * 校验 Model Card JSON；返回 blockers（空=通过）。
     *
     * @param json Model Card JSON
     * @return blocker 文案列表
     */
    public static List<String> modelCardBlockers(String json) {
        List<String> blockers = new ArrayList<>();
        if (json == null || json.isBlank()) {
            blockers.add("Model Card 缺失");
            return blockers;
        }
        JsonNode node;
        try {
            node = MAPPER.readTree(json);
        } catch (Exception ex) {
            blockers.add("Model Card 不是合法 JSON");
            return blockers;
        }
        if (node == null || !node.isObject()) {
            blockers.add("Model Card 必须是 JSON 对象");
            return blockers;
        }
        if (node.path("schemaVersion").asInt(0) != 1) {
            blockers.add("Model Card schemaVersion 必须为 1");
        }
        for (String field : REQUIRED_FIELDS) {
            JsonNode value = node.path(field);
            if (!value.isTextual() || value.asText().isBlank()) {
                blockers.add("Model Card 缺少字段: " + field);
            } else if (value.asText().length() > MAX_FIELD_LENGTH) {
                blockers.add("Model Card 字段过长: " + field);
            } else if (TEXT_FIELDS.contains(field) && isPlaceholderText(value.asText())) {
                blockers.add("Model Card 字段为占位内容: " + field);
            }
        }
        return blockers;
    }

    /** 判断文本是否为“无/待补充/测试”等占位内容。 */
    public static boolean isPlaceholderText(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[。.!！?？;；,，\\s]+$", "");
        return PLACEHOLDER_VALUES.contains(normalized);
    }

    /**
     * 校验评测摘要；返回 blockers（空=通过）。
     *
     * @param json evalSummaryJson
     * @return blocker 文案列表
     */
    public static List<String> evalBlockers(String json) {
        List<String> blockers = new ArrayList<>();
        if (json == null || json.isBlank()) {
            blockers.add("评测摘要缺失");
            return blockers;
        }
        JsonNode node;
        try {
            node = MAPPER.readTree(json);
        } catch (Exception ex) {
            blockers.add("评测摘要不是合法 JSON");
            return blockers;
        }
        if (node == null || !node.isObject()) {
            blockers.add("评测摘要必须是 JSON 对象");
            return blockers;
        }
        if (!node.path("score").isNumber()) {
            blockers.add("评测分数缺失");
        }
        if (!node.path("gatePassed").asBoolean(false)) {
            blockers.add("评测门禁未通过（gatePassed=false）");
        }
        return blockers;
    }

    /**
     * 发布门禁 blockers = 评测 + Model Card。
     *
     * @param evalSummaryJson 评测摘要
     * @param modelCardJson   Model Card
     * @return blockers
     */
    public static List<String> releaseBlockers(String evalSummaryJson, String modelCardJson) {
        List<String> blockers = new ArrayList<>(evalBlockers(evalSummaryJson));
        blockers.addAll(modelCardBlockers(modelCardJson));
        return blockers;
    }
}
