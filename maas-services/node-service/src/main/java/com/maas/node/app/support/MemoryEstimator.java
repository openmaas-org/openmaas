/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 显存/内存估算器（ADR-0007）。
 *
 * <p>三层：静态预算（权重 + KV cache + 开销）对比节点预算（离散显存或统一内存含 GTT）。
 * 纯计算，无副作用，便于单测。</p>
 *
 * <p>分层：app/support。</p>
 */
@Component
public class MemoryEstimator {

    private static final long GIB = 1024L * 1024 * 1024;

    private final double reserveRatio;
    private final long reserveMinBytes;
    private final double overheadFactor;

    public MemoryEstimator(
            @Value("${maas.node.memory.reserve-ratio:0.15}") double reserveRatio,
            @Value("${maas.node.memory.reserve-min-gib:4}") long reserveMinGib,
            @Value("${maas.node.memory.overhead-factor:1.2}") double overheadFactor) {
        this.reserveRatio = reserveRatio;
        this.reserveMinBytes = reserveMinGib * GIB;
        this.overheadFactor = overheadFactor;
    }

    /** 估算所需模型元数据（来自 base-model-service /meta）。 */
    public record ModelMeta(Long parameterCount, Integer contextLength, Integer numLayers,
                            Integer numKvHeads, Integer headDim, Integer hiddenSize,
                            String quantFormat, String weightFormat, Long sizeBytes) {
    }

    /** 估算结果。 */
    public record Estimate(long weightsBytes, long kvCacheBytes, long requiredBytes,
                           long budgetBytes, boolean fits, String memoryKind, List<String> notes) {
    }

    /**
     * 估算模型在节点上的资源需求与预算。
     *
     * @param capability    节点硬件能力（hardware-capability）
     * @param meta          模型元数据
     * @param contextLength 上下文长度（&lt;=0 时回退模型默认）
     * @param batch         并发批大小（&lt;=0 时按 1）
     * @return 估算结果
     */
    public Estimate estimate(JsonNode capability, ModelMeta meta, int contextLength, int batch) {
        List<String> notes = new ArrayList<>();
        long seq = contextLength > 0 ? contextLength : (meta.contextLength() == null ? 4096 : meta.contextLength());
        int concurrency = batch > 0 ? batch : 1;

        long weights = meta.sizeBytes() != null && meta.sizeBytes() > 0
                ? meta.sizeBytes()
                : (meta.parameterCount() == null ? 0 : (long) (meta.parameterCount() * bytesPerParam(meta)));
        if (weights <= 0) {
            notes.add("缺少参数量/体积，权重估算为 0");
        }

        long kv = 0;
        if (meta.numLayers() != null && meta.headDim() != null) {
            int kvHeads = meta.numKvHeads() != null ? meta.numKvHeads()
                    : (meta.hiddenSize() != null ? Math.max(1, meta.hiddenSize() / meta.headDim()) : 1);
            // 2(K,V) × layers × kvHeads × headDim × seq × batch × 2 bytes(fp16)
            kv = 2L * meta.numLayers() * kvHeads * meta.headDim() * seq * concurrency * 2L;
        } else {
            notes.add("缺少 num_layers/head_dim，KV cache 未计入（可能低估）");
        }

        long required = (long) ((weights + kv) * overheadFactor);

        Budget budget = budget(capability);
        boolean fits = required <= budget.bytes();
        if (!fits) {
            notes.add(String.format("所需 %s 超过预算 %s（%s）", human(required), human(budget.bytes()), budget.kind()));
        }
        return new Estimate(weights, kv, required, budget.bytes(), fits, budget.kind(), notes);
    }

    private record Budget(long bytes, String kind) {
    }

    /** 计算可用预算：离散显存 or 统一内存（系统内存与 GTT 取小）。 */
    private Budget budget(JsonNode capability) {
        JsonNode acc = firstAccelerator(capability);
        long memTotal = capability == null ? 0 : capability.path("cpu").path("memory_total_bytes").asLong(0);
        long memFree = capability == null ? 0 : capability.path("cpu").path("memory_free_bytes").asLong(0);
        long reserveOs = Math.max(reserveMinBytes, (long) (reserveRatio * memTotal));

        if (acc == null) {
            return new Budget(Math.max(0, memFree - reserveOs), "cpu");
        }
        boolean unified = acc.path("unified_memory").asBoolean(false);
        long accTotal = acc.path("memory_total_bytes").asLong(0);
        long accFree = acc.path("memory_free_bytes").asLong(0);
        long gttFree = acc.path("gtt_free_bytes").asLong(0);
        if (unified) {
            long byRam = Math.max(0, memFree - reserveOs);
            // 独占 carve-out（显存条目显著小于系统内存）：GPU 可用 = 显存可用 + GTT 可用；
            // 共享 aperture（iGPU，显存≈系统内存）：只用 GTT 上限，避免与系统内存重复计数（F7）。
            boolean exclusiveCarveout = accTotal > 0 && memTotal > 0 && accTotal < memTotal / 2;
            long gpuCap = exclusiveCarveout ? (accFree + gttFree) : gttFree;
            long limit = gpuCap > 0 ? Math.min(byRam, gpuCap) : byRam;
            return new Budget(limit, "unified");
        }
        long reserveGpu = Math.max(reserveMinBytes, (long) (reserveRatio * accTotal));
        return new Budget(Math.max(0, accFree - reserveGpu), "discrete");
    }

    private static JsonNode firstAccelerator(JsonNode capability) {
        JsonNode accs = capability == null ? null : capability.path("accelerators");
        return accs != null && accs.isArray() && !accs.isEmpty() ? accs.get(0) : null;
    }

    /** 每参数字节：按量化/权重格式推断。 */
    private static double bytesPerParam(ModelMeta meta) {
        String q = ((meta.quantFormat() == null ? "" : meta.quantFormat()) + " "
                + (meta.weightFormat() == null ? "" : meta.weightFormat())).toLowerCase();
        if (q.contains("int4") || q.contains("4bit") || q.contains("awq") || q.contains("gptq")) {
            return 0.5;
        }
        if (q.contains("int8") || q.contains("8bit")) {
            return 1;
        }
        if (q.contains("fp32") || q.contains("float32")) {
            return 4;
        }
        return 2;
    }

    private static String human(long bytes) {
        if (bytes >= GIB) {
            return String.format("%.2f GiB", bytes / (double) GIB);
        }
        return String.format("%.1f MiB", bytes / (1024.0 * 1024));
    }
}
