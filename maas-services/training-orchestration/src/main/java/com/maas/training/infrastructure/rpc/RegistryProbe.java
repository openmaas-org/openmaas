/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.rpc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 镜像 registry 可达性探测（Docker Registry v2）。
 *
 * <p>分层：infrastructure。检查 {@code <registry>/v2/<repo>/manifests/<tag>} 是否存在；结果带 TTL 缓存，
 * 探测失败（超时/网络）视为不可达但不抛异常。</p>
 */
@Component
public class RegistryProbe {

    private static final Logger log = LoggerFactory.getLogger(RegistryProbe.class);
    /** 结果缓存 TTL（60s）。 */
    private static final long TTL_MS = 60_000L;

    private final RestClient client;

    /** 定期清理过期 registry 探测缓存。 */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${maas.training.registry-probe-clean-ms:300000}")
    public void cleanupCache() {
        long cutoff = System.currentTimeMillis() - 5 * 60_000L;
        cache.entrySet().removeIf(entry -> entry.getValue()[1] < cutoff);
    }

    /** registry 地址（用于 HttpURLConnection 架构探测）。 */
    private final String registryUrl;

    /** 缓存：repo:tag → (available, at)。 */
    private final ConcurrentHashMap<String, long[]> cache = new ConcurrentHashMap<>();

    public RegistryProbe(@Value("${maas.training.registry-url:http://zot:5000}") String registryUrl) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(1500);
        f.setReadTimeout(2500);
        this.registryUrl = registryUrl;
        this.client = RestClient.builder().baseUrl(registryUrl).requestFactory(f).build();
    }

    /**
     * 探测镜像是否存在于本地 registry。
     *
     * @param imageRef 镜像引用（可含 registry host，如 host:5000/maas/model-trainer:tag）
     * @return 是否可达/存在
     */
    public boolean available(String imageRef) {
        if (imageRef == null || imageRef.isBlank()) {
            return false;
        }
        String ref = stripHost(imageRef);
        int idx = ref.lastIndexOf(':');
        if (idx <= 0) {
            return false;
        }
        String repo = ref.substring(0, idx);
        String tag = ref.substring(idx + 1);
        String key = repo + ":" + tag;
        long now = System.currentTimeMillis();
        long[] hit = cache.get(key);
        if (hit != null && now - hit[1] < TTL_MS) {
            return hit[0] == 1;
        }
        boolean ok = probe(repo, tag);
        cache.put(key, new long[]{ok ? 1 : 0, now});
        return ok;
    }

    /**
     * 探测镜像在本地 registry 是否存在且**包含指定架构**（多架构 index 时校验子平台）。
     *
     * @param imageRef 镜像引用
     * @param arch     目标架构（amd64/arm64；空则退化为 available）
     * @return 是否可用
     */
    public boolean availableForArch(String imageRef, String arch) {
        if (arch == null || arch.isBlank()) {
            return available(imageRef);
        }
        String a = arch.trim().toLowerCase();
        if (a.startsWith("arm64")) {
            a = "arm64";
        } else if (a.startsWith("x86_64") || a.startsWith("amd64")) {
            a = "amd64";
        }
        if (imageRef == null || imageRef.isBlank()) {
            return false;
        }
        String ref = stripHost(imageRef);
        int idx = ref.lastIndexOf(':');
        if (idx <= 0) {
            return false;
        }
        String repo = ref.substring(0, idx);
        String tag = ref.substring(idx + 1);
        String key = repo + ":" + tag + "#" + a;
        long now = System.currentTimeMillis();
        long[] hit = cache.get(key);
        if (hit != null && now - hit[1] < TTL_MS) {
            return hit[0] == 1;
        }
        boolean ok = probeArch(repo, tag, a);
        cache.put(key, new long[]{ok ? 1 : 0, now});
        return ok;
    }

    /**
     * 架构校验（三态）：manifest 存在且可判定时返回 true/false；不存在或无法判定返回 null。
     *
     * @param imageRef 镜像引用
     * @param arch     目标架构（amd64/arm64）
     * @return Boolean（null=无法判定）
     */
    public Boolean archCheck(String imageRef, String arch) {
        if (arch == null || arch.isBlank() || imageRef == null || imageRef.isBlank()) {
            return null;
        }
        String a = arch.trim().toLowerCase();
        if (a.startsWith("arm64")) {
            a = "arm64";
        } else if (a.startsWith("x86_64") || a.startsWith("amd64")) {
            a = "amd64";
        }
        String ref = stripHost(imageRef);
        int idx = ref.lastIndexOf(':');
        if (idx <= 0) {
            return null;
        }
        try {
            String repo = ref.substring(0, idx);
            String tag = ref.substring(idx + 1);
            String accept = "application/vnd.oci.image.index.v1+json,"
                    + "application/vnd.docker.distribution.manifest.list.v2+json,"
                    + "application/vnd.docker.distribution.manifest.v2+json,"
                    + "application/vnd.oci.image.manifest.v1+json";
            String body = httpGet("http://" + registryHost() + "/v2/" + repo + "/manifests/" + tag, accept);
            if (body == null) {
                return null;  // 不在本地 registry：无法判定，交由调用方决定
            }
            com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
            if (root.has("manifests")) {
                for (com.fasterxml.jackson.databind.JsonNode m : root.path("manifests")) {
                    if (m.path("platform").path("architecture").asText("").toLowerCase().startsWith(a)) {
                        return true;
                    }
                }
                return false;
            }
            String cfg = root.path("config").path("digest").asText("");
            if (cfg.isBlank()) {
                return null;
            }
            String cfgBody = httpGet("http://" + registryHost() + "/v2/" + repo + "/blobs/" + cfg, "*/*");
            if (cfgBody == null) {
                return null;
            }
            String imageArch = new com.fasterxml.jackson.databind.ObjectMapper().readTree(cfgBody)
                    .path("architecture").asText("");
            return imageArch.toLowerCase().startsWith(a);
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[REGISTRY PROBE] archCheck {}#{} failed: {}", ref, a, String.valueOf(ex));
            return null;
        }
    }

    /** 拉取 manifest 判断是否含目标架构（index 看子平台；单平台读 config.architecture）。 */
    private boolean probeArch(String repo, String tag, String arch) {
        try {
            String accept = "application/vnd.oci.image.index.v1+json,"
                    + "application/vnd.docker.distribution.manifest.list.v2+json,"
                    + "application/vnd.docker.distribution.manifest.v2+json,"
                    + "application/vnd.oci.image.manifest.v1+json";
            String body = httpGet("http://" + registryHost() + "/v2/" + repo + "/manifests/" + tag, accept);
            if (body == null) {
                return false;
            }
            com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
            if (root.has("manifests")) {
                for (com.fasterxml.jackson.databind.JsonNode m : root.path("manifests")) {
                    String aa = m.path("platform").path("architecture").asText("");
                    if (aa.toLowerCase().startsWith(arch)) {
                        return true;
                    }
                }
                return false;
            }
            String cfg = root.path("config").path("digest").asText("");
            if (cfg.isBlank()) {
                return true;  // 无法判定时按可用（兼容旧 manifest）
            }
            String cfgBody = httpGet("http://" + registryHost() + "/v2/" + repo + "/blobs/" + cfg, "*/*");
            if (cfgBody == null) {
                return false;
            }
            String imageArch = new com.fasterxml.jackson.databind.ObjectMapper().readTree(cfgBody)
                    .path("architecture").asText("");
            return imageArch.toLowerCase().startsWith(arch);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[REGISTRY PROBE] arch {}:{}#{} failed: {}", repo, tag, arch, String.valueOf(ex));
            return false;
        }
    }

    /** registry 主机（去 scheme）。 */
    private String registryHost() {
        String base = this.registryUrl == null ? "" : this.registryUrl.trim();
        base = base.replaceFirst("^https?://", "");
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** 简单 GET（HttpURLConnection，避免 RestClient 多 Accept 与 String 反序列化冲突）。 */
    private String httpGet(String url, String accept) throws java.io.IOException {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Accept", accept);
        conn.setConnectTimeout(1500);
        conn.setReadTimeout(2500);
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            conn.disconnect();
            return null;
        }
        try (java.io.InputStream in = conn.getInputStream()) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private boolean probe(String repo, String tag) {
        try {
            var res = client.get().uri("/v2/" + repo + "/manifests/" + tag)
                    .header("Accept", "application/vnd.docker.distribution.manifest.v2+json,"
                            + "application/vnd.oci.image.manifest.v1+json,"
                            + "application/vnd.docker.distribution.manifest.list.v2+json,"
                            + "application/vnd.oci.image.index.v1+json")
                    .retrieve().toBodilessEntity();
            return res.getStatusCode().is2xxSuccessful();
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            // 404/401 等：明确不存在/无权限
            return false;
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[REGISTRY PROBE] {}:{} failed: {}", repo, tag, ex.getMessage());
            return false;
        }
    }

    private String stripHost(String imageRef) {
        String ref = imageRef.trim();
        // 形如 host[:port]/a/b:tag：首个 '/' 前含 '.' 或 ':' 视为 host
        int slash = ref.indexOf('/');
        if (slash > 0) {
            String head = ref.substring(0, slash);
            if (head.contains(".") || head.contains(":") || "localhost".equals(head)) {
                return ref.substring(slash + 1);
            }
        }
        return ref;
    }
}
