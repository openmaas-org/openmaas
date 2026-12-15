/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 本地镜像仓库主机解析：优先显式配置，否则由公开地址推导 &lt;host&gt;:15000。 */
@Component
public class RegistryHostResolver {

    private final String registryHost;
    private final String publicHost;

    public RegistryHostResolver(@Value("${maas.node.registry-host:}") String registryHost,
                                @Value("${maas.node.public-host:}") String publicHost) {
        this.registryHost = registryHost;
        this.publicHost = publicHost;
    }

    /** 解析 registry 主机（host[:port]）。 */
    public String resolve(HttpServletRequest request) {
        if (registryHost != null && !registryHost.isBlank()) {
            return registryHost;
        }
        String host = PublicUrlResolver.host(publicHost, request);
        String hostOnly = host.contains(":") ? host.substring(0, host.indexOf(':')) : host;
        return hostOnly + ":15000";
    }
}
