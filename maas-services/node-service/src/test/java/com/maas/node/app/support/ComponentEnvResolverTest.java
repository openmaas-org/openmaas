/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import com.maas.node.domain.entity.Node;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 组件环境注入测试。 */
class ComponentEnvResolverTest {

    private ComponentEnvResolver resolver() {
        return new ComponentEnvResolver("maas.example.com:18080", "registry.example.com:15000", "tok", "boot",
                "", "", "", "", false, "https://hf-mirror.com", "https://modelscope.cn", "", "");
    }

    private Node node() {
        Node n = new Node();
        n.setNodeId("node-1");
        n.setTenantId(0L);
        return n;
    }

    @Test
    void pullerGetsHubMinioToken() {
        Map<String, String> env = resolver().resolve("model-puller", node(), Map.of());
        assertEquals("ws://maas.example.com:18080/ws/runtime", env.get("MAAS_HUB_URL"));
        assertEquals("minio.example.com:19000", env.get("MAAS_MINIO_ENDPOINT"));
        assertEquals("node-1", env.get("MAAS_NODE_ID"));
        assertEquals("boot", env.get("MAAS_BOOTSTRAP_TOKEN"));
        assertEquals("tok", env.get("MAAS_INTERNAL_TOKEN"));
        assertEquals("http://admin.example.com:18090", env.get("MAAS_ADMIN_URL"));
        assertEquals("maas-models", env.get("MAAS_MINIO_BUCKET"));
    }

    @Test
    void trainerUsesTrainingHub() {
        Map<String, String> env = resolver().resolve("model-trainer", node(), Map.of());
        assertEquals("ws://maas.example.com:18080/ws/training", env.get("MAAS_HUB_URL"));
    }

    @Test
    void datasetHubAndBucket() {
        Map<String, String> env = resolver().resolve("dataset-importer", node(), Map.of());
        assertEquals("ws://maas.example.com:18080/ws/dataset", env.get("MAAS_HUB_URL"));
        assertEquals("maas-datasets", env.get("MAAS_MINIO_BUCKET"));
    }

    @Test
    void imageBuilderGetsImageUrl() {
        Map<String, String> env = resolver().resolve("image-builder", node(), Map.of());
        assertEquals("http://192.0.2.10:18092", env.get("MAAS_IMAGE_URL"));
        assertEquals("registry.example.com:15000", env.get("MAAS_REGISTRY_URL"));
        assertEquals("node-1", env.get("MAAS_BUILDER_NODE_ID"));
        assertEquals("registry.example.com:15000/maas/cache/builder:buildcache", env.get("MAAS_BUILDER_CACHE_REF"));
        assertFalse(env.containsKey("MAAS_HUB_URL"));
        assertFalse(env.containsKey("TRIVY_DB_REPOSITORY"));
    }

    @Test
    void scannerGetsRegistryAndDbEnv() {
        Map<String, String> env = resolver().resolve("image-scanner", node(), Map.of());
        assertEquals("http://192.0.2.10:18092", env.get("MAAS_IMAGE_URL"));
        assertEquals("registry.example.com:15000", env.get("MAAS_REGISTRY_URL"));
        assertEquals("registry.example.com:15000/public/base/tool/trivy-db:2", env.get("TRIVY_DB_REPOSITORY"));
        assertEquals("tok", env.get("MAAS_INTERNAL_TOKEN"));
        assertFalse(env.containsKey("MAAS_BUILDER_NODE_ID"));
        assertFalse(env.containsKey("MAAS_HUB_URL"));
    }

    @Test
    void userEnvOverridesDefaults() {
        Map<String, String> env = resolver().resolve("model-ollama-worker", node(),
                Map.of("MAAS_HUB_URL", "ws://custom/ws/serving", "MAAS_MINIO_ENDPOINT", "custom:9000"));
        assertEquals("ws://custom/ws/serving", env.get("MAAS_HUB_URL"));
        assertEquals("custom:9000", env.get("MAAS_MINIO_ENDPOINT"));
        assertTrue(env.containsKey("MAAS_NODE_ID"));
    }
}
