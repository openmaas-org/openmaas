/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.vo;

/** 推理引擎。 */
public enum Engine {

    /** vLLM。 */
    VLLM("vllm"),

    /** Text Generation Inference。 */
    TGI("tgi"),

    /** Ollama。 */
    OLLAMA("ollama"),

    /** transformers + PEFT（CPU/小模型/LoRA 调试）。 */
    TRANSFORMERS("transformers"),

    /** llama.cpp（GGUF，CPU/ROCm HIP）。 */
    LLAMA_CPP("llama-cpp");

    private final String wire;

    Engine(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /**
     * 由 wire 值解析（大小写不敏感）。
     *
     * @param value wire 值
     * @return 枚举
     */
    public static Engine fromWire(String value) {
        for (Engine engine : values()) {
            if (engine.wire.equalsIgnoreCase(value)) {
                return engine;
            }
        }
        throw new IllegalArgumentException("unknown Engine: " + value);
    }
}
