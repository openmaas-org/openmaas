/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import com.maas.serving.domain.vo.Engine;

import java.util.List;

/**
 * 推理端点可创建能力目录。
 *
 * <p>分层：app/support。创建校验与能力查询共用同一份定义，避免 UI 与后端漂移。</p>
 */
public final class InferenceCapabilityCatalog {

    /** 能力约束。 */
    public record Constraints(int replicas, List<String> deploymentTypes) {
    }

    /** 单引擎能力。 */
    public record EngineCapability(
            String engine,
            boolean enabled,
            List<String> artifactTypes,
            List<String> formats,
            String streaming,
            String disabledReason) {
    }

    /** 能力快照。 */
    public record Capabilities(List<EngineCapability> engines, Constraints constraints) {
    }

    private static final List<EngineCapability> ENGINES = List.of(
            new EngineCapability(Engine.VLLM.wire(), true,
                    List.of("base", "adapter", "merged", "quantized", "pruned"),
                    List.of("safetensors"), "segmented", null),
            new EngineCapability(Engine.LLAMA_CPP.wire(), true,
                    List.of("gguf"), List.of("gguf"), "none", null),
            new EngineCapability(Engine.TRANSFORMERS.wire(), false,
                    List.of(), List.of(), "none", "新端点不支持，仅保留历史展示"),
            new EngineCapability(Engine.TGI.wire(), false,
                    List.of(), List.of(), "none", "未接入"),
            new EngineCapability(Engine.OLLAMA.wire(), true,
                    List.of("base", "merged", "quantized", "gguf"),
                    List.of("safetensors", "gguf"), "segmented", null));

    private static final Constraints CONSTRAINTS = new Constraints(1, List.of("process"));

    private InferenceCapabilityCatalog() {
    }

    /**
     * 获取当前能力快照。
     *
     * @return 能力快照
     */
    public static Capabilities capabilities() {
        return new Capabilities(ENGINES, CONSTRAINTS);
    }

    /**
     * 判断引擎是否允许新建端点。
     *
     * @param engine 引擎
     * @return 允许返回 true
     */
    public static boolean isCreatable(Engine engine) {
        return engine != null && ENGINES.stream()
                .anyMatch(item -> item.enabled() && item.engine().equals(engine.wire()));
    }

    /**
     * 可创建引擎的 wire 名称，用于错误提示。
     *
     * @return wire 名称列表
     */
    public static List<String> creatableEngineWires() {
        return ENGINES.stream().filter(EngineCapability::enabled)
                .map(EngineCapability::engine).toList();
    }
}
