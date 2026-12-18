/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 浏览器可达的 MinIO 预签名基址解析。
 *
 * <p>优先级：显式配置的 maas.minio.public-endpoint（反向代理/固定域名）
 * &gt; 当前请求 Host 主机 + maas.minio.public-port（默认 19000）。
 * 多 IP/多实例部署时由请求 Host 决定主机，避免写死 MAAS_HOST_IP。</p>
 */
public class MinioPublicEndpointResolver {

    private final String configuredEndpoint;
    private final int publicPort;

    public MinioPublicEndpointResolver(String configuredEndpoint, int publicPort) {
        this.configuredEndpoint = configuredEndpoint == null ? "" : configuredEndpoint.trim();
        this.publicPort = publicPort;
    }

    /**
     * 解析当前请求对应的 MinIO 公网预签名基址。
     *
     * @param request 当前请求
     * @return 无尾部斜杠的 endpoint
     */
    public String resolve(HttpServletRequest request) {
        if (!configuredEndpoint.isBlank()) {
            return PublicUrlResolver.trimTrailingSlash(configuredEndpoint);
        }
        String scheme = PublicUrlResolver.scheme(request);
        String host = PublicUrlResolver.hostOnly(PublicUrlResolver.host(request));
        if (publicPort > 0) {
            return scheme + "://" + host + ":" + publicPort;
        }
        return scheme + "://" + host;
    }
}
