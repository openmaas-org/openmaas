/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.serving.domain.entity.InferenceModelAlias;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * OpenAI 兼容入口的别名/模型范围校验支持。
 *
 * <p>分层：app/support。别名允许常见模型命名中的斜杠、点、冒号。</p>
 */
public final class InferenceOpenAiSupport {

    private static final Pattern ALIAS_PATTERN =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:/-]{0,127}$");

    private InferenceOpenAiSupport() {
    }

    /** 规范化并校验逻辑模型别名。 */
    public static String normalizeAlias(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (!ALIAS_PATTERN.matcher(value).matches()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "model alias 非法：需以字母或数字开头，仅含字母/数字/._:/-，最长 128");
        }
        return value;
    }

    /** 规范化目标类型。 */
    public static String normalizeTargetType(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!InferenceModelAlias.TARGET_ENDPOINT.equals(value)
                && !InferenceModelAlias.TARGET_ROUTE.equals(value)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "targetType 仅支持 endpoint/route");
        }
        return value;
    }

    /** 规范化 Key 允许模型列表；空列表表示不限制。 */
    public static List<String> normalizeAllowedModels(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> normalized = new ArrayList<>();
        for (String value : values) {
            String alias = normalizeAlias(value);
            if (!normalized.contains(alias)) {
                normalized.add(alias);
            }
        }
        return normalized;
    }

    /** 序列化允许模型列表；空返回 null。 */
    public static String toAllowedModelsJson(ObjectMapper objectMapper, List<String> aliases) {
        if (aliases == null || aliases.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(aliases);
        } catch (Exception ex) {
            throw new IllegalStateException("serialize allowed models failed", ex);
        }
    }

    /** 解析允许模型列表；空返回空列表，非法数据 fail-closed。 */
    public static List<String> parseAllowedModels(ObjectMapper objectMapper, String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            return parsed == null ? List.of() : List.copyOf(parsed);
        } catch (Exception ex) {
            throw new IllegalStateException("invalid allowed models json", ex);
        }
    }
}
