/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import com.maas.node.domain.entity.Node;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 组件运行时环境解析：为节点上部署的组件注入可达的控制面/存储地址。
 *
 * <p>根因背景：组件容器在节点上运行，`localhost` 指向容器自身；未注入 env 时会落到运行时默认
 * 的 `localhost:*` 导致连接被拒。此类按角色派生标准 env（用户显式 env 优先）。</p>
 *
 * <p>分层：app/support。地址派生与管理面固定端口一致（网关 18080、image-service 18092、MinIO 19000）。</p>
 */
@Component
public class ComponentEnvResolver {

    private final String publicHost;
    private final String registryHost;
    private final String internalToken;
    private final String bootstrapToken;
    private final String imagePublicUrl;
    private final String minioEndpoint;
    private final String minioAccessKey;
    private final String minioSecretKey;
    private final boolean minioSecure;
    private final String hfEndpoint;
    private final String modelscopeEndpoint;
    private final String adminUrl;
    private final String builderCacheRef;

    public ComponentEnvResolver(@Value("${maas.node.public-host:}") String publicHost,
                                @Value("${maas.node.registry-host:}") String registryHost,
                                @Value("${maas.node.internal-token:${maas.internal-token:}}") String internalToken,
                                @Value("${maas.node.bootstrap-token:${MAAS_BOOTSTRAP_TOKEN:dev-bootstrap-token}}") String bootstrapToken,
                                @Value("${maas.node.components.image-public-url:}") String imagePublicUrl,
                                @Value("${maas.node.components.minio-endpoint:}") String minioEndpoint,
                                @Value("${maas.node.components.minio-access-key:}") String minioAccessKey,
                                @Value("${maas.node.components.minio-secret-key:}") String minioSecretKey,
                                @Value("${maas.node.components.minio-secure:false}") boolean minioSecure,
                                @Value("${maas.node.components.hf-endpoint:https://hf-mirror.com}") String hfEndpoint,
                                @Value("${maas.node.components.modelscope-endpoint:https://modelscope.cn}") String modelscopeEndpoint,
                                @Value("${maas.node.components.admin-url:}") String adminUrl,
                                @Value("${maas.node.image-builder.cache-ref:}") String builderCacheRef) {
        this.publicHost = publicHost;
        this.registryHost = registryHost;
        this.internalToken = internalToken;
        this.bootstrapToken = bootstrapToken;
        this.imagePublicUrl = imagePublicUrl;
        this.minioEndpoint = minioEndpoint;
        this.minioAccessKey = minioAccessKey;
        this.minioSecretKey = minioSecretKey;
        this.minioSecure = minioSecure;
        this.hfEndpoint = hfEndpoint;
        this.modelscopeEndpoint = modelscopeEndpoint;
        this.adminUrl = adminUrl;
        this.builderCacheRef = builderCacheRef;
    }

    /** 管理面主机（不带端口）：优先 publicHost，其次 registryHost，最后 localhost。 */
    String managementHost() {
        String src = publicHost != null && !publicHost.isBlank() ? publicHost : registryHost;
        if (src == null || src.isBlank()) {
            return "localhost";
        }
        String s = src.replaceFirst("^https?://", "");
        int colon = s.indexOf(':');
        return colon > 0 ? s.substring(0, colon) : s;
    }

    /** 组件环境中使用的 registry host；未显式配置时从管理面 host 派生。 */
    private String effectiveRegistryHost() {
        if (registryHost != null && !registryHost.isBlank()) {
            return registryHost;
        }
        String host = managementHost();
        return host.isBlank() || "localhost".equals(host) ? "" : host + ":15000";
    }

    /** 角色对应的 hub WebSocket 路径；未知/null 表示无 hub（如 image-builder）。 */
    static String hubPath(String role) {
        if (role == null) {
            return null;
        }
        return switch (role) {
            case "model-puller" -> "/ws/runtime";
            case "model-trainer" -> "/ws/training";
            case "dataset-importer" -> "/ws/dataset";
            case "model-ollama-worker", "inference-worker", "model-inference-worker" -> "/ws/serving";
            case "model-compressor" -> "/ws/compress";
            default -> null;
        };
    }

    /**
     * 解析组件环境（默认值 + 用户覆盖）。
     *
     * @param role    组件角色
     * @param node    目标节点
     * @param userEnv 用户显式 env（优先）
     * @return 合并后的环境变量
     */
    public Map<String, String> resolve(String role, Node node, Map<String, String> userEnv) {
        return resolve(role, node, userEnv, null);
    }

    /**
     * 解析组件环境变量。
     *
     * @param componentName 组件实例名（如 image-builder 容器名，用于上报执行器）
     */
    public Map<String, String> resolve(String role, Node node, Map<String, String> userEnv, String componentName) {
        String host = managementHost();
        String nodeId = node == null ? "" : node.getNodeId();
        Map<String, String> env = new LinkedHashMap<>();
        // 通用
        env.put("MAAS_NODE_ID", nodeId);
        if (node != null && node.getTenantId() != null) {
            env.put("MAAS_TENANT_ID", String.valueOf(node.getTenantId()));
        }
        if (bootstrapToken != null && !bootstrapToken.isBlank()) {
            env.put("MAAS_BOOTSTRAP_TOKEN", bootstrapToken);
        }
        if (internalToken != null && !internalToken.isBlank()) {
            env.put("MAAS_INTERNAL_TOKEN", internalToken);
        }
        // 平台设置：admin-service 内部地址（不走网关；/internal/** 不经网关路由）
        env.put("MAAS_ADMIN_URL", adminUrl != null && !adminUrl.isBlank() ? adminUrl : "http://" + host + ":18090");
        // 通告主机（推理端点 endpointUrl 等）
        env.put("MAAS_ADVERTISE_HOST", host);
        env.put("MAAS_HF_ENDPOINT", hfEndpoint);
        env.put("MAAS_MODELSCOPE_ENDPOINT", modelscopeEndpoint);
        env.put("MAAS_MINIO_ENDPOINT", minioEndpoint != null && !minioEndpoint.isBlank()
                ? minioEndpoint : host + ":19000");
        if (minioAccessKey != null && !minioAccessKey.isBlank()) {
            env.put("MAAS_MINIO_ACCESS_KEY", minioAccessKey);
        }
        if (minioSecretKey != null && !minioSecretKey.isBlank()) {
            env.put("MAAS_MINIO_SECRET_KEY", minioSecretKey);
        }
        env.put("MAAS_MINIO_SECURE", String.valueOf(minioSecure));
        env.put("MAAS_MINIO_BUCKET", "dataset-importer".equals(role) ? "maas-datasets" : "maas-models");
        // 角色 hub
        String hub = hubPath(role);
        if (hub != null) {
            env.put("MAAS_HUB_URL", "ws://" + host + ":18080" + hub);
        }
        // image-builder 专用
        if ("image-builder".equals(role)) {
            env.put("MAAS_IMAGE_URL", imagePublicUrl != null && !imagePublicUrl.isBlank()
                    ? imagePublicUrl : "http://" + host + ":18092");
            String effectiveRegistry = effectiveRegistryHost();
            if (!effectiveRegistry.isBlank()) {
                env.put("MAAS_REGISTRY_URL", effectiveRegistry);
            }
            env.put("MAAS_BUILDER_NODE_ID", nodeId);
            // 构建缓存：默认启用 registry 远程缓存（跨节点/持久复用层，避免重复下载基础镜像层）
            String cacheRef = builderCacheRef != null && !builderCacheRef.isBlank()
                    ? builderCacheRef
                    : (!effectiveRegistry.isBlank()
                        ? effectiveRegistry + "/maas/cache/builder:buildcache" : "");
            if (!cacheRef.isBlank()) {
                env.put("MAAS_BUILDER_CACHE_REF", cacheRef);
            }
            // 名称/主机兜底：避免回退容器主机名（ID）
            env.put("MAAS_BUILDER_NAME", componentName != null && !componentName.isBlank() ? componentName : role);
            env.put("MAAS_BUILDER_HOST", node != null && node.getHostname() != null && !node.getHostname().isBlank()
                    ? node.getHostname() : nodeId);
        }
        // scanner（独立扫描器）：只读 registry + 内网漏洞库，无 builder env
        if ("image-scanner".equals(role) || "scanner".equals(role)) {
            env.put("MAAS_IMAGE_URL", imagePublicUrl != null && !imagePublicUrl.isBlank()
                    ? imagePublicUrl : "http://" + host + ":18092");
            String effectiveRegistry = effectiveRegistryHost();
            if (!effectiveRegistry.isBlank()) {
                env.put("MAAS_REGISTRY_URL", effectiveRegistry);
                env.put("TRIVY_DB_REPOSITORY", effectiveRegistry + "/public/base/tool/trivy-db:2");
                env.put("TRIVY_JAVA_DB_REPOSITORY", effectiveRegistry + "/public/base/tool/trivy-java-db:1");
                env.put("TRIVY_INSECURE", "true");
            }
            env.put("MAAS_SCANNER_NAME", componentName == null ? "" : componentName);
            env.put("MAAS_SCANNER_HOST", node != null && node.getHostname() != null ? node.getHostname() : "");
        }
        // 用户显式 env 覆盖（非空值）
        if (userEnv != null) {
            userEnv.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null) {
                    env.put(k, v);
                }
            });
        }
        return env;
    }
}
