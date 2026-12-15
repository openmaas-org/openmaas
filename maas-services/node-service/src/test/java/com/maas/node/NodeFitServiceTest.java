/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.node.app.port.ModelCatalog;
import com.maas.node.app.service.EngineResolver;
import com.maas.node.app.service.NodeFitService;
import com.maas.node.app.support.MemoryEstimator;
import com.maas.node.infrastructure.manifest.YamlEngineCatalog;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * NodeFitService 单测：stub 模型元数据 + 真实引擎清单/估算器，验证 fit 与 re-plan 备选。
 */
class NodeFitServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static NodeFitService service;
    private static JsonNode amdCapability;

    @BeforeAll
    static void setup() throws Exception {
        Path path = Path.of("../../deploy/engines/engines.yaml");
        if (!Files.exists(path)) {
            path = Path.of("deploy/engines/engines.yaml");
        }
        EngineResolver resolver = new EngineResolver(new YamlEngineCatalog(MAPPER, path.toString()));
        MemoryEstimator estimator = new MemoryEstimator(0.15, 4, 1.2);
        ModelCatalog stub = (modelId, tenantId) -> new MemoryEstimator.ModelMeta(
                494_032_512L, 32768, 24, 2, 64, 896, null, "safetensors", 1_000_000_000L);
        service = new NodeFitService(stub, estimator, resolver);
        amdCapability = MAPPER.readTree("""
                {"cpu":{"memory_total_bytes":68719476736,"memory_free_bytes":25769803776},
                 "accelerators":[{"vendor":"amd","arch":"gfx1151","unified_memory":true,
                   "memory_total_bytes":68719476736,"memory_free_bytes":25769803776,
                   "gtt_total_bytes":17179869184,"gtt_free_bytes":17179869184}],
                 "host":{"container_runtime":"docker"}}""");
    }

    @Test
    void fitsWithReplanAlternatives() {
        NodeFitService.NodeFitResponse r = service.fit(amdCapability, 1L, 0L, 0, 1);
        assertTrue(r.fits());
        assertNotNull(r.recommendedEngine());
        // 格式鸿沟：模型 safetensors → vLLM 无需重格式化；Ollama 需 GGUF
        var byEngine = r.alternatives().stream()
                .collect(java.util.stream.Collectors.toMap(NodeFitService.Alternative::engine, a -> a));
        assertFalse(byEngine.get("vllm").requiresReformat());
        assertTrue(byEngine.get("ollama").requiresReformat());
    }

    @Test
    void rejectsWhenContextTooLarge() {
        NodeFitService.NodeFitResponse r = service.fit(amdCapability, 1L, 0L, 2_000_000, 1);
        assertFalse(r.fits());
        assertFalse(r.reasons().isEmpty());
    }
}
