/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * configJson 显存利用率解析测试（M2：per-endpoint gpu_memory_util）。
 */
class InferConfigTest {

    @Test
    @DisplayName("读取 snake_case / camelCase 字段")
    void readsBothKeys() {
        assertEquals(Double.valueOf(0.1), InferConfig.gpuMemoryUtil("{\"gpu_memory_util\":0.1}"));
        assertEquals(Double.valueOf(0.2), InferConfig.gpuMemoryUtil("{\"gpuMemoryUtil\":0.2}"));
        assertEquals(Double.valueOf(0.5), InferConfig.gpuMemoryUtil(
                "{\"max_tokens\":2048,\"gpu_memory_util\":0.5,\"temperature\":0.7}"));
    }

    @Test
    @DisplayName("缺失/非法/越界返回 null（运行时兜底默认）")
    void invalidReturnsNull() {
        assertNull(InferConfig.gpuMemoryUtil(null));
        assertNull(InferConfig.gpuMemoryUtil(""));
        assertNull(InferConfig.gpuMemoryUtil("{\"max_tokens\":2048}"));
        assertNull(InferConfig.gpuMemoryUtil("{\"gpu_memory_util\":0.01}"));
        assertNull(InferConfig.gpuMemoryUtil("{\"gpu_memory_util\":0.99}"));
        assertNull(InferConfig.gpuMemoryUtil("{\"gpu_memory_util\":\"high\"}"));
        assertNull(InferConfig.gpuMemoryUtil("not-json"));
    }

    @Test
    @DisplayName("解析 max_model_len（snake/camel，>=128）")
    void readsMaxModelLen() {
        assertEquals(Integer.valueOf(4096), InferConfig.maxModelLen("{\"max_model_len\":4096}"));
        assertEquals(Integer.valueOf(8192), InferConfig.maxModelLen("{\"maxModelLen\":8192}"));
        assertNull(InferConfig.maxModelLen("{\"max_tokens\":256}"));
        assertNull(InferConfig.maxModelLen("{\"max_model_len\":64}"));
        assertNull(InferConfig.maxModelLen("{\"max_model_len\":\"long\"}"));
        assertNull(InferConfig.maxModelLen(null));
    }
    @Test
    @DisplayName("解析 idle_ttl_seconds（空=继承，0=禁用）")
    void readsIdleTtlOverride() {
        assertEquals(Integer.valueOf(0), InferConfig.idleTtlSeconds("{\"idle_ttl_seconds\":0}"));
        assertEquals(Integer.valueOf(300), InferConfig.idleTtlSeconds("{\"idleTtlSeconds\":300}"));
        assertNull(InferConfig.idleTtlSeconds("{\"max_tokens\":256}"));
        assertNull(InferConfig.idleTtlSeconds("{\"idle_ttl_seconds\":-1}"));
        assertNull(InferConfig.idleTtlSeconds("{\"idle_ttl_seconds\":86401}"));
        assertNull(InferConfig.idleTtlSeconds(null));
    }

}
