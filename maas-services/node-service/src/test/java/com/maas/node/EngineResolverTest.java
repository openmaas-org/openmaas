/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.node.app.service.EngineResolver;
import com.maas.node.infrastructure.manifest.YamlEngineCatalog;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EngineResolver 单测：以真实 engines.yaml 判定 AMD gfx1151 / CPU / NVIDIA 三态。
 */
class EngineResolverTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static EngineResolver resolver;
    private static JsonNode amdCapability;
    private static JsonNode cpuCapability;
    private static JsonNode nvidiaCapability;
    private static JsonNode jetsonCapability;

    @BeforeAll
    static void setup() throws Exception {
        Path path = Path.of("../../deploy/engines/engines.yaml");
        if (!Files.exists(path)) {
            path = Path.of("deploy/engines/engines.yaml");
        }
        resolver = new EngineResolver(new YamlEngineCatalog(MAPPER, path.toString()));
        amdCapability = MAPPER.readTree("""
                {"accelerators":[{"vendor":"amd","arch":"gfx1151","driver_version":"6.14",
                 "unified_memory":true,"container_tool_ready":true}],
                 "host":{"container_runtime":"docker"}}""");
        cpuCapability = MAPPER.readTree("""
                {"accelerators":[],"host":{"container_runtime":"docker"}}""");
        nvidiaCapability = MAPPER.readTree("""
                {"accelerators":[{"vendor":"nvidia","arch":"sm_90","driver_version":"550.54",
                 "container_tool_ready":true}],"host":{"container_runtime":"docker"}}""");
        jetsonCapability = MAPPER.readTree("""
                {"accelerators":[{"vendor":"nvidia","arch":"sm_87","platform":"l4t","driver_version":"515.65",
                 "container_tool_ready":true}],
                 "host":{"arch":"aarch64","container_runtime":"docker"}}""");
    }

    private static Map<String, EngineResolver.EngineCompatibility> byId(
            EngineResolver.EngineCompatibilityResponse r) {
        return r.engines().stream().collect(Collectors.toMap(
                EngineResolver.EngineCompatibility::engine, Function.identity()));
    }

    @Test
    void amdGfx1151Tiers() {
        EngineResolver.EngineCompatibilityResponse r = resolver.resolve(amdCapability);
        Map<String, EngineResolver.EngineCompatibility> m = byId(r);
        assertEquals("amd", r.vendor());
        assertEquals("gfx1151", r.arch());
        // vLLM：厂商支持但架构不在列表且 support_level=experimental → 实验
        assertEquals("experimental", m.get("vllm").status());
        assertTrue(m.get("vllm").reasons().stream().anyMatch(s -> s.contains("gfx1151")));
        // 后端镜像选择：amd → rocm，ollama → default
        assertEquals("rocm", m.get("vllm").backend());
        assertTrue(m.get("vllm").image().contains("vllm-openai-rocm"));
        assertEquals("default", m.get("ollama").backend());
        assertTrue(m.get("ollama").image().contains("ollama"));
        assertEquals("recommended", m.get("ollama").status());
        assertEquals("recommended", m.get("llama-cpp").status());
        assertEquals("ollama", r.recommendedEngine());
    }

    @Test
    void cpuOnlySkipsGpuEngines() {
        EngineResolver.EngineCompatibilityResponse r = resolver.resolve(cpuCapability);
        Map<String, EngineResolver.EngineCompatibility> m = byId(r);
        assertEquals("cpu", r.vendor());
        assertNull(m.get("vllm"));
        assertEquals("recommended", m.get("ollama").status());
        assertEquals("recommended", m.get("llama-cpp").status());
    }

    @Test
    void nvidiaSm90SupportsVllm() {
        EngineResolver.EngineCompatibilityResponse r = resolver.resolve(nvidiaCapability);
        Map<String, EngineResolver.EngineCompatibility> m = byId(r);
        assertEquals("nvidia", r.vendor());
        assertEquals("recommended", m.get("vllm").status());
        assertEquals("vllm", r.recommendedEngine());
        assertEquals("cuda", m.get("vllm").backend());
        assertTrue(m.get("vllm").image().contains("vllm-openai"));
    }

    @Test
    void jetsonUsesCudaJetsonBackend() {
        EngineResolver.EngineCompatibilityResponse r = resolver.resolve(jetsonCapability);
        Map<String, EngineResolver.EngineCompatibility> m = byId(r);
        assertEquals("nvidia", r.vendor());
        // Jetson 走独立 cuda-jetson 后端（避免误用通用 cuda-amd64）；未实测前非 recommended
        assertEquals("cuda-jetson", m.get("vllm").backend());
        assertTrue(m.get("vllm").image().contains("jetson"));
        assertEquals("cuda-jetson", m.get("llama-cpp").backend());
        assertTrue(m.get("llama-cpp").image().contains("jetson"));
    }
}
