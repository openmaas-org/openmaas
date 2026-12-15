/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 推理实例 configJson 解析辅助。
 *
 * <p>分层：app/support。读取显存利用率、上下文长度与输出上限，供 serve/chat 使用。</p>
 */
public final class InferConfig {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 显存利用率合法区间（与协议 schema 一致）。 */
    public static final double MIN_GPU_MEMORY_UTIL = 0.05;
    public static final double MAX_GPU_MEMORY_UTIL = 0.95;
    /** 最大上下文长度下限（与协议 schema 一致）。 */
    public static final int MIN_MAX_MODEL_LEN = 128;
    /** 最大上下文长度上限（防御性，避免误配）。 */
    public static final int MAX_MAX_MODEL_LEN = 1_048_576;
    /** 单次输出上限（防御性，避免误配）。 */
    public static final int MAX_MAX_TOKENS = 16_384;

    private InferConfig() {
    }

    /**
     * 解析显存利用率；缺失/非法返回 null（由运行时按默认值兜底）。
     *
     * @param configJson 端点推理参数 JSON，可空
     * @return 0.05~0.95 或 null
     */
    public static Double gpuMemoryUtil(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(configJson);
            JsonNode value = node.hasNonNull("gpu_memory_util")
                    ? node.get("gpu_memory_util") : node.get("gpuMemoryUtil");
            if (value == null || value.isNull() || !value.isNumber()) {
                return null;
            }
            double util = value.asDouble();
            if (util < MIN_GPU_MEMORY_UTIL || util > MAX_GPU_MEMORY_UTIL) {
                return null;
            }
            return util;
        } catch (Exception ex) {  // noqa: BLE001 - 非法 JSON 视为未配置
            return null;
        }
    }

    /**
     * 解析 Ollama 端点显存预算（MiB）；缺失/非法返回 null。
     *
     * @param configJson 端点推理参数 JSON，可空
     * @return 512~1048576 或 null
     */
    public static Integer gpuMemoryMb(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(configJson);
            JsonNode value = node.hasNonNull("gpu_memory_mb")
                    ? node.get("gpu_memory_mb") : node.get("gpuMemoryMb");
            if (value == null || value.isNull() || !value.isNumber()) {
                return null;
            }
            int mb = value.asInt();
            return mb >= 512 && mb <= 1_048_576 ? mb : null;
        } catch (Exception ex) {  // noqa: BLE001 - 非法 JSON 视为未配置
            return null;
        }
    }

    /**
     * 解析端点空闲卸载覆盖值；null=继承 GPU 策略，0=禁用，>0=秒。
     *
     * @param configJson 端点推理参数 JSON，可空
     * @return 0~86400 或 null
     */
    public static Integer idleTtlSeconds(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(configJson);
            JsonNode value = node.hasNonNull("idle_ttl_seconds")
                    ? node.get("idle_ttl_seconds") : node.get("idleTtlSeconds");
            if (value == null || value.isNull() || !value.isNumber()) {
                return null;
            }
            int seconds = value.asInt();
            return seconds >= 0 && seconds <= 86_400 ? seconds : null;
        } catch (Exception ex) {  // noqa: BLE001 - 非法 JSON 视为未配置
            return null;
        }
    }

    /**
     * 解析默认输出上限；缺失/非法返回 null（由聊天服务兜底）。
     *
     * @param configJson 端点推理参数 JSON，可空
     * @return 1~16384 或 null
     */
    public static Integer maxTokens(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(configJson);
            JsonNode value = node.hasNonNull("max_tokens")
                    ? node.get("max_tokens") : node.get("maxTokens");
            if (value == null || value.isNull() || !value.isNumber()) {
                return null;
            }
            int tokens = value.asInt();
            if (tokens < 1 || tokens > MAX_MAX_TOKENS) {
                return null;
            }
            return tokens;
        } catch (Exception ex) {  // noqa: BLE001 - 非法 JSON 视为未配置
            return null;
        }
    }

    /**
     * 解析最大上下文长度；缺失/非法返回 null（由运行时用模型默认值兜底）。
     *
     * @param configJson 端点推理参数 JSON，可空
     * @return 128~1048576 或 null
     */
    public static Integer maxModelLen(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(configJson);
            JsonNode value = node.hasNonNull("max_model_len")
                    ? node.get("max_model_len") : node.get("maxModelLen");
            if (value == null || value.isNull() || !value.isNumber()) {
                return null;
            }
            int len = value.asInt();
            if (len < MIN_MAX_MODEL_LEN || len > MAX_MAX_MODEL_LEN) {
                return null;
            }
            return len;
        } catch (Exception ex) {  // noqa: BLE001 - 非法 JSON 视为未配置
            return null;
        }
    }
}
