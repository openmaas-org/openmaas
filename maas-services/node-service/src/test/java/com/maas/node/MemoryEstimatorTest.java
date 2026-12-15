/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.node.app.support.MemoryEstimator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MemoryEstimator 单测：统一内存（含 GTT）/ 离散显存两类预算与模型规模判定。
 */
class MemoryEstimatorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long GIB = 1024L * 1024 * 1024;
    private final MemoryEstimator estimator = new MemoryEstimator(0.15, 4, 1.2);

    private JsonNode unifiedCapability() throws Exception {
        return MAPPER.readTree("""
                {"cpu":{"memory_total_bytes":%d,"memory_free_bytes":%d},
                 "accelerators":[{"vendor":"amd","arch":"gfx1151","unified_memory":true,
                   "memory_total_bytes":%d,"memory_free_bytes":%d,
                   "gtt_total_bytes":%d,"gtt_free_bytes":%d}]}"""
                .formatted(64 * GIB, 24 * GIB, 64 * GIB, 24 * GIB, 16 * GIB, 16 * GIB));
    }

    private JsonNode discreteCapability() throws Exception {
        return MAPPER.readTree("""
                {"cpu":{"memory_total_bytes":%d,"memory_free_bytes":%d},
                 "accelerators":[{"vendor":"nvidia","arch":"sm_90","unified_memory":false,
                   "memory_total_bytes":%d,"memory_free_bytes":%d}]}"""
                .formatted(256 * GIB, 200 * GIB, 80 * GIB, 60 * GIB));
    }

    @Test
    void smallModelFitsUnifiedMemory() throws Exception {
        MemoryEstimator.ModelMeta meta = new MemoryEstimator.ModelMeta(
                494_032_512L, 32768, 24, 2, 64, 896, null, "safetensors", 1_000_000_000L);
        MemoryEstimator.Estimate est = estimator.estimate(unifiedCapability(), meta, 32768, 1);
        assertTrue(est.fits());
        assertEquals("unified", est.memoryKind());
        // 统一内存预算 = min(24GiB-9.6GiB, 16GiB) = 14.4GiB
        assertTrue(est.budgetBytes() > 14 * GIB && est.budgetBytes() < 15 * GIB);
    }

    @Test
    void largeModelRejectedOnUnifiedMemory() throws Exception {
        MemoryEstimator.ModelMeta meta = new MemoryEstimator.ModelMeta(
                7_615_616_512L, 32768, 28, 4, 128, 3584, "none", "safetensors", null);
        MemoryEstimator.Estimate est = estimator.estimate(unifiedCapability(), meta, 32768, 1);
        assertFalse(est.fits());
        assertEquals("unified", est.memoryKind());
        assertTrue(est.requiredBytes() > est.budgetBytes());
    }

    @Test
    void discreteGpuBudget() throws Exception {
        MemoryEstimator.ModelMeta meta = new MemoryEstimator.ModelMeta(
                494_032_512L, 4096, 24, 2, 64, 896, null, "safetensors", 1_000_000_000L);
        MemoryEstimator.Estimate est = estimator.estimate(discreteCapability(), meta, 4096, 1);
        assertTrue(est.fits());
        assertEquals("discrete", est.memoryKind());
        // 预算 ≈ 60GiB - max(4GiB, 15%×80GiB=12GiB) = 48GiB
        assertTrue(est.budgetBytes() > 47 * GIB && est.budgetBytes() < 49 * GIB);
    }

    @Test
    void unifiedExclusiveCarveoutIncludesVramPlusGtt() throws Exception {
        // 独占 carve-out：显存 8GiB（免费 6GiB）/ GTT 4GiB / 系统 64GiB（免费 40GiB）
        JsonNode cap = MAPPER.readTree("""
                {"cpu":{"memory_total_bytes":%d,"memory_free_bytes":%d},
                 "accelerators":[{"vendor":"amd","unified_memory":true,
                   "memory_total_bytes":%d,"memory_free_bytes":%d,
                   "gtt_total_bytes":%d,"gtt_free_bytes":%d}]}"""
                .formatted(64 * GIB, 40 * GIB, 8 * GIB, 6 * GIB, 4 * GIB, 4 * GIB));
        MemoryEstimator.ModelMeta meta = new MemoryEstimator.ModelMeta(
                494_032_512L, 4096, 12, 2, 64, 768, null, "safetensors", 1_000_000_000L);
        MemoryEstimator.Estimate est = estimator.estimate(cap, meta, 4096, 1);
        assertEquals("unified", est.memoryKind());
        // gpuCap = 6GiB(显存可用) + 4GiB(GTT) = 10GiB，小于 byRam(40-9.6=30.4GiB)
        assertTrue(est.budgetBytes() > 9 * GIB && est.budgetBytes() < 11 * GIB);
    }

    @Test
    void missingArchFieldsProducesNote() throws Exception {
        MemoryEstimator.ModelMeta meta = new MemoryEstimator.ModelMeta(
                7_000_000_000L, 8192, null, null, null, null, null, "safetensors", null);
        MemoryEstimator.Estimate est = estimator.estimate(discreteCapability(), meta, 0, 1);
        assertTrue(est.notes().stream().anyMatch(s -> s.contains("KV cache")));
    }
}
