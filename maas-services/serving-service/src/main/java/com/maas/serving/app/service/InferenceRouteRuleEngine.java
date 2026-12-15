/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Canary 业务规则引擎：对响应做确定性质量门禁。
 *
 * <p>分层：app。规则来自 gatePolicyJson.rules；未配置 rules 时不采样。</p>
 */
@Service
public class InferenceRouteRuleEngine {

    /** 常见拒答短语（仅在 forbidRefusal=true 时启用）。 */
    private static final List<String> REFUSAL_PATTERNS = List.of(
            "抱歉", "无法", "不能", "cannot", "unable", "I'm sorry", "As an AI");

    private final ObjectMapper objectMapper;

    public InferenceRouteRuleEngine(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 执行规则。
     *
     * @param gatePolicyJson 路由策略 JSON
     * @param content        响应正文
     * @param finishReason   结束原因
     * @param toolCalls      工具调用数组（可空）
     * @return 规则结果
     */
    public RuleResult evaluate(String gatePolicyJson, String content, String finishReason,
                               JsonNode toolCalls) {
        JsonNode rules = parseRules(gatePolicyJson);
        if (rules == null || rules.isEmpty()) {
            return RuleResult.disabled();
        }
        List<String> failures = new ArrayList<>();
        String text = content == null ? "" : content;
        if (rules.path("nonEmpty").asBoolean(true) && text.isBlank()) {
            failures.add("response empty");
        }
        int maxChars = rules.path("maxChars").asInt(0);
        if (maxChars > 0 && text.length() > maxChars) {
            failures.add("response too long: " + text.length() + " > " + maxChars);
        }
        JsonNode json = null;
        boolean requiresJson = rules.path("json").asBoolean(false)
                || (rules.path("requiredKeys").isArray() && rules.path("requiredKeys").size() > 0);
        if (requiresJson) {
            try {
                json = objectMapper.readTree(text);
            } catch (Exception ex) {
                failures.add("response is not valid JSON");
            }
        }
        if (json != null) {
            for (JsonNode key : rules.path("requiredKeys")) {
                if (!json.has(key.asText())) {
                    failures.add("missing key: " + key.asText());
                }
            }
        }
        if (rules.path("forbidRefusal").asBoolean(false)) {
            String lower = text.toLowerCase();
            for (String pattern : REFUSAL_PATTERNS) {
                if (lower.contains(pattern.toLowerCase())) {
                    failures.add("refusal pattern: " + pattern);
                    break;
                }
            }
        }
        for (JsonNode pattern : rules.path("forbiddenPatterns")) {
            if (text.contains(pattern.asText())) {
                failures.add("forbidden pattern: " + pattern.asText());
            }
        }
        JsonNode allowed = rules.path("allowedFinishReasons");
        if (allowed.isArray() && allowed.size() > 0) {
            boolean ok = false;
            for (JsonNode item : allowed) {
                if (item.asText().equals(finishReason)) {
                    ok = true;
                    break;
                }
            }
            if (!ok) {
                failures.add("finish_reason not allowed: " + finishReason);
            }
        }
        if (rules.path("toolArgsJson").asBoolean(false) && toolCalls != null && toolCalls.isArray()) {
            for (JsonNode call : toolCalls) {
                String args = call.path("function").path("arguments").asText("");
                try {
                    objectMapper.readTree(args);
                } catch (Exception ex) {
                    failures.add("tool arguments not valid JSON");
                    break;
                }
            }
        }
        return failures.isEmpty()
                ? new RuleResult(true, true, "ok")
                : new RuleResult(true, false, String.join("; ", failures));
    }

    private JsonNode parseRules(String gatePolicyJson) {
        if (gatePolicyJson == null || gatePolicyJson.isBlank()) {
            return null;
        }
        try {
            JsonNode rules = objectMapper.readTree(gatePolicyJson).path("rules");
            return rules.isObject() ? rules : null;
        } catch (Exception ex) {
            return null;
        }
    }

    /** 规则执行结果。 */
    public record RuleResult(boolean enabled, boolean passed, String reason) {
        static RuleResult disabled() {
            return new RuleResult(false, true, "disabled");
        }
    }
}
