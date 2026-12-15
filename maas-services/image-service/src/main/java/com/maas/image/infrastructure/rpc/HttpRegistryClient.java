/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.rpc;

import com.maas.image.app.port.RegistryClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.util.Optional;

/** Zot / OCI Registry v2 客户端：manifest、blob 与删除。 */
@Component
public class HttpRegistryClient implements RegistryClient {

    private static final Logger log = LoggerFactory.getLogger(HttpRegistryClient.class);

    /** 接受的 manifest 类型（索引/列表/单平台）。 */
    private static final String ACCEPT = String.join(",",
            "application/vnd.oci.image.index.v1+json",
            "application/vnd.docker.distribution.manifest.list.v2+json",
            "application/vnd.oci.image.manifest.v1+json",
            "application/vnd.docker.distribution.manifest.v2+json");

    private final RestClient client;
    private final String baseUrl;

    @Autowired
    public HttpRegistryClient(@Value("${maas.image.registry-url:}") String registryUrl,
                              @Value("${maas.image.registry-user:}") String user,
                              @Value("${maas.image.registry-password:}") String password) {
        this.baseUrl = normalize(registryUrl);
        this.client = build(this.baseUrl, user, password);
    }

    /** 测试用：注入已构建客户端与基地址。 */
    HttpRegistryClient(RestClient client, String baseUrl) {
        this.client = client;
        this.baseUrl = normalize(baseUrl);
    }

    private static String normalize(String registryUrl) {
        return registryUrl == null ? "" : registryUrl.replaceAll("/$", "");
    }

    private static RestClient build(String baseUrl, String user, String password) {
        if (baseUrl.isBlank()) {
            return null;
        }
        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl)
                .requestFactory(timeoutFactory());
        if ((user != null && !user.isBlank()) || (password != null && !password.isBlank())) {
            builder.defaultHeaders(h -> h.setBasicAuth(user == null ? "" : user, password == null ? "" : password));
        }
        return builder.build();
    }

    /** 带超时的请求工厂：避免 registry/上游不可达时无限阻塞（如移动 tag 解析挂起）。 */
    private static org.springframework.http.client.ClientHttpRequestFactory timeoutFactory() {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        return factory;
    }

    /** 拼装 URI（不转义仓库路径中的斜杠与 digest 冒号）。 */
    private URI uri(String path) {
        return URI.create(baseUrl + path);
    }

    @Override
    public boolean deleteManifest(String repository, String digest) {
        if (client == null || repository == null || digest == null) {
            return false;
        }
        try {
            client.method(HttpMethod.DELETE)
                    .uri(uri("/v2/" + repository + "/manifests/" + digest))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE GC] delete manifest failed repo={} digest={}: {}", repository, digest, ex.getMessage());
            return false;
        }
    }

    @Override
    public Optional<Manifest> getManifest(String repository, String reference) {
        if (client == null) {
            return Optional.empty();
        }
        try {
            ResponseEntity<byte[]> resp = client.get()
                    .uri(uri("/v2/" + repository + "/manifests/" + reference))
                    .header(HttpHeaders.ACCEPT, ACCEPT)
                    .retrieve()
                    .toEntity(byte[].class);
            return Optional.of(new Manifest(resp.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE),
                    resp.getHeaders().getFirst("Docker-Content-Digest"), resp.getBody()));
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE REGISTRY] get manifest failed repo={} ref={}: {}", repository, reference, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<String> resolveDigest(String repository, String reference) {
        if (client == null) {
            return Optional.empty();
        }
        try {
            ResponseEntity<Void> resp = client.method(HttpMethod.HEAD)
                    .uri(uri("/v2/" + repository + "/manifests/" + reference))
                    .header(HttpHeaders.ACCEPT, ACCEPT)
                    .retrieve()
                    .toBodilessEntity();
            return Optional.ofNullable(resp.getHeaders().getFirst("Docker-Content-Digest"));
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE REGISTRY] resolve digest failed repo={} ref={}: {}", repository, reference, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<byte[]> getBlob(String repository, String digest) {
        if (client == null) {
            return Optional.empty();
        }
        try {
            ResponseEntity<byte[]> resp = client.get()
                    .uri(uri("/v2/" + repository + "/blobs/" + digest))
                    .retrieve()
                    .toEntity(byte[].class);
            // 部分 registry 返回 307 重定向到存储后端，需手动跟随
            if (resp.getStatusCode().is3xxRedirection()) {
                String location = resp.getHeaders().getFirst(HttpHeaders.LOCATION);
                if (location != null) {
                    return Optional.ofNullable(RestClient.create().get().uri(location)
                            .retrieve().body(byte[].class));
                }
            }
            return Optional.ofNullable(resp.getBody());
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE REGISTRY] get blob failed repo={} digest={}: {}", repository, digest, ex.getMessage());
            return Optional.empty();
        }
    }
}
