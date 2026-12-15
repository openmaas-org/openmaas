/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.training.app.port.TrainerCatalog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;

/**
 * 超参配方校验器（ADR-0014 / D5、D6）。
 *
 * <p>分层：app/support。按所选配方（trainerId 优先，否则按 method 匹配）的 {@code hyperparams}
 * schema 校验提交的超参：类型/范围/枚举/数组/必填/适用性（visibleWhen.field=method）。
 * 无 schema 或未匹配到配方时降级为自由透传。</p>
 */
@Component
public class RecipeHyperparamValidator {

    private final TrainerCatalog trainerCatalog;
    private final ObjectMapper objectMapper;
    private final boolean strictUnknown;

    public RecipeHyperparamValidator(TrainerCatalog trainerCatalog,
                                     ObjectMapper objectMapper,
                                     @Value("${maas.training.hyperparams.strict:true}") boolean strictUnknown) {
        this.trainerCatalog = trainerCatalog;
        this.objectMapper = objectMapper;
        this.strictUnknown = strictUnknown;
    }

    /**
     * 校验超参。
     *
     * @param trainerId   配方 ID，可空
     * @param method      训练方法 wire，可空
     * @param hyperparams 提交的超参，可空
     * @throws BizException 42201 校验失败
     */
    public void validate(String trainerId, String method, Map<String, Object> hyperparams) {
        JsonNode recipe = selectRecipe(trainerId, method);
        if (recipe == null) {
            return;
        }
        JsonNode schema = recipe.path("hyperparams");
        if (!schema.isObject() || schema.isEmpty()) {
            return;
        }
        JsonNode config = hyperparams == null ? null : objectMapper.valueToTree(hyperparams);

        if (config != null && config.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = config.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode spec = schema.get(e.getKey());
                if (spec == null || !spec.isObject()) {
                    if (strictUnknown) {
                        fail("未知超参: " + e.getKey());
                    }
                    continue;
                }
                checkValue(e.getKey(), spec, e.getValue(), method);
            }
        }
        checkRequired(schema, config);
    }

    /** 逐项类型/范围/枚举/数组校验。 */
    private void checkValue(String key, JsonNode spec, JsonNode value, String method) {
        String type = spec.path("type").asText("");
        switch (type) {
            case "number" -> {
                requireNumber(key, value);
                checkRange(key, spec, value.asDouble());
            }
            case "integer" -> {
                if (!value.isIntegralNumber()) {
                    fail(key + " 应为整数");
                }
                checkRange(key, spec, value.asDouble());
            }
            case "boolean" -> {
                if (!value.isBoolean()) {
                    fail(key + " 应为布尔值");
                }
            }
            case "string" -> {
                if (!value.isTextual()) {
                    fail(key + " 应为字符串");
                }
                if (spec.hasNonNull("pattern")) {
                    String p = spec.path("pattern").asText();
                    if (!value.asText().matches(p)) {
                        fail(key + " 不满足格式 " + p);
                    }
                }
            }
            case "enum" -> checkEnum(key, spec, value);
            case "array" -> checkArray(key, spec, value);
            default -> { /* 未知 type：跳过 */ }
        }
        checkApplicability(key, spec, method);
    }

    /** 数值型校验。 */
    private void requireNumber(String key, JsonNode value) {
        if (!value.isNumber()) {
            fail(key + " 应为数值");
        }
    }

    private void checkRange(String key, JsonNode spec, double v) {
        if (spec.hasNonNull("minimum") && v < spec.path("minimum").asDouble()) {
            fail(key + " 小于最小值 " + spec.path("minimum").asDouble());
        }
        if (spec.hasNonNull("maximum") && v > spec.path("maximum").asDouble()) {
            fail(key + " 大于最大值 " + spec.path("maximum").asDouble());
        }
        if (spec.hasNonNull("multipleOf")) {
            double m = spec.path("multipleOf").asDouble();
            if (m > 0 && Math.abs(v / m - Math.round(v / m)) > 1e-9) {
                fail(key + " 应为 " + m + " 的倍数");
            }
        }
    }

    private void checkEnum(String key, JsonNode spec, JsonNode value) {
        JsonNode allowed = spec.path("enum");
        if (!allowed.isArray()) {
            return;
        }
        for (JsonNode a : allowed) {
            if ((a.isNumber() && value.isNumber() && a.asDouble() == value.asDouble())
                    || a.asText().equals(value.asText())) {
                return;
            }
        }
        fail(key + " 取值不在允许范围");
    }

    private void checkArray(String key, JsonNode spec, JsonNode value) {
        if (!value.isArray()) {
            fail(key + " 应为数组");
        }
        int size = value.size();
        if (spec.hasNonNull("minItems") && size < spec.path("minItems").asInt()) {
            fail(key + " 元素过少（< " + spec.path("minItems").asInt() + "）");
        }
        if (spec.hasNonNull("maxItems") && size > spec.path("maxItems").asInt()) {
            fail(key + " 元素过多（> " + spec.path("maxItems").asInt() + "）");
        }
        if ("string".equals(spec.path("items").asText(""))) {
            for (JsonNode item : value) {
                if (!item.isTextual()) {
                    fail(key + " 元素应为字符串");
                }
            }
        }
    }

    /** 适用性：visibleWhen.field=method 时，method 必须满足 equals/in。 */
    private void checkApplicability(String key, JsonNode spec, String method) {
        JsonNode vw = spec.path("visibleWhen");
        if (!vw.isObject() || !"method".equals(vw.path("field").asText(""))) {
            return;
        }
        String m = method == null ? "" : method;
        boolean ok;
        if (vw.hasNonNull("equals")) {
            ok = m.equals(vw.path("equals").asText());
        } else if (vw.path("in").isArray()) {
            ok = false;
            for (JsonNode n : vw.path("in")) {
                if (m.equals(n.asText())) {
                    ok = true;
                    break;
                }
            }
        } else {
            ok = true;
        }
        if (!ok) {
            fail(key + " 不适用于 method=" + m);
        }
    }

    /** required 且无默认值且未提交 → 失败。 */
    private void checkRequired(JsonNode schema, JsonNode config) {
        Iterator<Map.Entry<String, JsonNode>> it = schema.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            JsonNode spec = e.getValue();
            boolean required = spec.path("required").asBoolean(false);
            boolean hasDefault = spec.has("default") && !spec.path("default").isNull();
            boolean provided = config != null && config.has(e.getKey());
            if (required && !hasDefault && !provided) {
                fail(e.getKey() + " 为必填");
            }
        }
    }

    /** 选择配方：trainerId 优先，否则按 method 匹配首个。 */
    private JsonNode selectRecipe(String trainerId, String method) {
        if (trainerId != null && !trainerId.isBlank()) {
            for (JsonNode t : trainerCatalog.trainers()) {
                if (trainerId.equals(t.path("id").asText(null))) {
                    return t;
                }
            }
            return null;
        }
        if (method == null || method.isBlank()) {
            return null;
        }
        for (JsonNode t : trainerCatalog.trainers()) {
            JsonNode methods = t.path("methods");
            if (methods.isArray()) {
                for (JsonNode m : methods) {
                    if (method.equals(m.asText())) {
                        return t;
                    }
                }
            }
        }
        return null;
    }

    private void fail(String detail) {
        throw new BizException(ErrorCode.TRAINING_HYPERPARAM_INVALID, detail);
    }
}
