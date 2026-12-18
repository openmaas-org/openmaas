/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.maas.common.web.PublicUrlResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 解析镜像仓库对用户展示可达的 host[:port]（显式配置 > 当前请求 Host > 内部回退）。 */
public final class ImageRegistryPublicUrl {

    private ImageRegistryPublicUrl() {
    }

    /**
     * 解析公网仓库 host[:port]。
     *
     * @param configuredPublicUrl 显式配置的对外仓库地址（可空）
     * @param fallbackHost        无请求上下文时的回退 host[:port]
     * @return host[:port]
     */
    public static String resolve(String configuredPublicUrl, String fallbackHost) {
        if (configuredPublicUrl != null && !configuredPublicUrl.isBlank()) {
            return hostOf(configuredPublicUrl);
        }
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            HttpServletRequest request = servletAttrs.getRequest();
            String host = PublicUrlResolver.hostOnly(PublicUrlResolver.host(request));
            if (!host.isBlank()) {
                String port = System.getenv().getOrDefault("MAAS_REGISTRY_PORT", "15000");
                if (port != null && !port.isBlank() && !port.equals("80") && !port.equals("443")) {
                    return host + ":" + port;
                }
                return host;
            }
        }
        return fallbackHost == null ? "" : fallbackHost;
    }

    private static String hostOf(String url) {
        String value = url.trim().replaceFirst("^https?://", "");
        int slash = value.indexOf('/');
        return slash > 0 ? value.substring(0, slash) : value;
    }
}
