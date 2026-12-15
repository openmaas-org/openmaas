/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.rpc;

import com.maas.node.app.port.RegistryClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 基于 Registry HTTP API 的摘要查询（HEAD/GET /v2/{repo}/manifests/{ref}）。
 *
 * <p>分层：infrastructure。</p>
 */
@Component
public class HttpRegistryClient implements RegistryClient {

    private static final Logger log = LoggerFactory.getLogger(HttpRegistryClient.class);
    private static final String ACCEPT =
            "application/vnd.oci.image.index.v1+json,"
                    + "application/vnd.docker.distribution.manifest.list.v2+json,"
                    + "application/vnd.oci.image.manifest.v1+json,"
                    + "application/vnd.docker.distribution.manifest.v2+json";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public ManifestInfo query(String image) {
        String headDigest = head(image);
        if (headDigest == null) {
            return ManifestInfo.unreachable(image);
        }
        Map<String, String> platforms = new LinkedHashMap<>();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(uri(image))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", ACCEPT)
                    .GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 == 2) {
                JsonNode node = objectMapper.readTree(response.body());
                JsonNode manifests = node.path("manifests");
                if (manifests.isArray()) {
                    for (JsonNode m : manifests) {
                        JsonNode platform = m.path("platform");
                        if (platform.isMissingNode() || !m.hasNonNull("digest")) {
                            continue;
                        }
                        String os = platform.path("os").asText("linux");
                        String arch = platform.path("architecture").asText("");
                        String variant = platform.path("variant").asText("");
                        if (!arch.isBlank()) {
                            platforms.put(os + "/" + arch + (variant.isBlank() ? "" : "/" + variant),
                                    m.get("digest").asText());
                        }
                    }
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[REGISTRY] index parse failed: {}", ex.getMessage());
        }
        return new ManifestInfo(image, headDigest, platforms, true);
    }

    @Override
    public Set<String> manifestDigests(String image) {
        Set<String> result = new LinkedHashSet<>();
        ManifestInfo info = query(image);
        if (info.digest() != null) {
            result.add(info.digest());
        }
        result.addAll(info.platformDigests().values());
        return result;
    }

    @Override
    public Set<String> listTags(String registry, String repository) {
        Set<String> tags = new LinkedHashSet<>();
        if (registry == null || registry.isBlank() || repository == null || repository.isBlank()) {
            return tags;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + registry + "/v2/" + repository + "/tags/list"))
                    .timeout(Duration.ofSeconds(5))
                    .GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 == 2) {
                JsonNode node = objectMapper.readTree(response.body());
                JsonNode arr = node.path("tags");
                if (arr.isArray()) {
                    arr.forEach(x -> tags.add(x.asText()));
                }
            }
        } catch (Exception ex) {  // noqa: BLE001 - 不可达降级为空
            log.debug("[REGISTRY] tags list failed {}/{}: {}", registry, repository, ex.getMessage());
        }
        return tags;
    }

    private URI uri(String image) {
        String[] parts = parse(image);
        return URI.create("http://" + parts[0] + "/v2/" + parts[1] + "/manifests/" + parts[2]);
    }

    /** 解析镜像引用为 [host, repo, tag]。 */
    private String[] parse(String image) {
        String ref = image.replaceFirst("^https?://", "");
        int slash = ref.indexOf('/');
        if (slash <= 0) {
            return new String[]{"", ref, "latest"};
        }
        String host = ref.substring(0, slash);
        String rest = ref.substring(slash + 1);
        int colon = rest.lastIndexOf(':');
        String repo = colon > 0 ? rest.substring(0, colon) : rest;
        String tag = colon > 0 ? rest.substring(colon + 1) : "latest";
        return new String[]{host, repo, tag};
    }

    private String head(String image) {
        if (image == null || image.isBlank()) {
            return null;
        }
        String[] parts = parse(image);
        if (parts[0].isBlank()) {
            return null;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + parts[0] + "/v2/" + parts[1] + "/manifests/" + parts[2]))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", ACCEPT)
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() / 100 != 2) {
                return null;
            }
            return response.headers().firstValue("Docker-Content-Digest").orElse(null);
        } catch (Exception ex) {  // noqa: BLE001 - 不可用降级
            log.warn("[REGISTRY] digest query failed image={}: {}", image, ex.getMessage());
            return null;
        }
    }
}
