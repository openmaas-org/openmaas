/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.runtime.ws;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;
import java.util.Map;

/**
 * 运行时组件类型，wire 值使用连字符（见 docs/protocol/ws-message-schema.json）。
 */
public enum WsRuntimeType {

    MODEL_PULLER("model-puller"),
    MODEL_COMPRESSOR("model-compressor"),
    MODEL_TRAINER("model-trainer"),
    OLLAMA_WORKER("model-ollama-worker"),
    IMAGEGEN_WORKER("imagegen-worker"),
    DATASET_IMPORTER("dataset-importer"),
    GPU_AGENT("gpu-agent"),
    NODE_AGENT("node-agent"),
    IMAGE_BUILDER("image-builder"),
    BUILDKIT("buildkit"),
    IMAGE_SCANNER("image-scanner"),
    MODEL_SCANNER("model-scanner"),
    DATASET_SCANNER("dataset-scanner"),
    DATASET_TRANSFORMER("dataset-transformer"),
    DATASET_INDEXER("dataset-indexer"),
    INFERENCE_WORKER("inference-worker"),
    MODEL_INFERENCE_WORKER("model-inference-worker"),
    SECURITY_CLAMD("security-clamd"),
    MODEL_PROVENANCE("model-provenance"),
    /** 未知/未登记的运行时类型（前向兼容：控制面遇到新角色不致命）。 */
    UNKNOWN("unknown");

    private final String wireName;

    WsRuntimeType(String wireName) {
        this.wireName = wireName;
    }

    @JsonValue
    public String wireName() {
        return wireName;
    }

    /** 是否 Ollama worker。 */
    public boolean isOllamaWorker() {
        return this == OLLAMA_WORKER;
    }

    /** 是否推理运行时（含 vLLM/llama.cpp worker）。 */
    public boolean isInferenceRuntime() {
        return isOllamaWorker() || this == MODEL_INFERENCE_WORKER || this == INFERENCE_WORKER;
    }

    /** 旧 wire 名 → 规范类型（过渡兼容；后续版本移除）。 */
    private static final Map<String, WsRuntimeType> DEPRECATED_WIRE = Map.of(
            "scanner", IMAGE_SCANNER,
            "clamd", SECURITY_CLAMD,
            "provenance", MODEL_PROVENANCE,
            "ollama-worker", OLLAMA_WORKER);

    /**
     * wire 值 → 枚举；未知值回退 {@link #UNKNOWN}（默认不抛，保证消息可解析、节点不误离线）。
     * 若需感知未知，可用 {@link #ofOrNull(String)}。
     */
    @JsonCreator
    public static WsRuntimeType fromWire(String value) {
        WsRuntimeType exact = ofOrNull(value);
        return exact == null ? UNKNOWN : exact;
    }

    /** wire 值 → 枚举；未知/空白返回 null（调用方自行决定拒绝或忽略）。 */
    public static WsRuntimeType ofOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(v -> v.wireName.equals(value))
                .findFirst()
                .orElseGet(() -> DEPRECATED_WIRE.get(value));
    }
}
