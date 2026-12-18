/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 对外可达地址解析：配置覆盖 > X-Forwarded-* > Forwarded > Host。
 *
 * <p>用于让管理面后端按当前请求返回浏览器可达地址，支持多 IP/多域名/反向代理场景；
 * 不应把静态 MAAS_HOST_IP 用于浏览器地址。</p>
 */
public final class PublicUrlResolver {

    private PublicUrlResolver() {
    }

    /**
     * 解析对外协议。
     *
     * @param request 请求
     * @return http/https
     */
    public static String scheme(HttpServletRequest request) {
        if (request == null) {
            return "http";
        }
        String xf = first(request.getHeader("X-Forwarded-Proto"));
        if (xf != null) {
            return xf.toLowerCase();
        }
        String fwd = forwardedParam(request.getHeader("Forwarded"), "proto");
        if (fwd != null) {
            return fwd.toLowerCase();
        }
        String scheme = request.getScheme();
        return scheme == null || scheme.isBlank() ? "http" : scheme;
    }

    /**
     * 解析对外 Host（host[:port]）。
     *
     * @param request 请求
     * @return host[:port]
     */
    public static String host(HttpServletRequest request) {
        if (request == null) {
            return "localhost:18080";
        }
        String xfHost = first(request.getHeader("X-Forwarded-Host"));
        if (xfHost != null) {
            return withForwardedPort(xfHost, request);
        }
        String fwdHost = forwardedParam(request.getHeader("Forwarded"), "host");
        if (fwdHost != null) {
            return withForwardedPort(fwdHost, request);
        }
        String host = first(request.getHeader("Host"));
        if (host != null) {
            return host;
        }
        String name = request.getServerName();
        int port = request.getServerPort();
        if (name == null || name.isBlank()) {
            return "localhost:18080";
        }
        boolean defaultPort = ("http".equalsIgnoreCase(scheme(request)) && port == 80)
                || ("https".equalsIgnoreCase(scheme(request)) && port == 443);
        return port > 0 && !defaultPort ? name + ":" + port : name;
    }

    /**
     * 解析对外基础地址（scheme://host[:port]）。
     *
     * @param request       请求
     * @param configuredBase 显式配置的对外基础地址，可空
     * @return 无尾部斜杠的基础地址
     */
    public static String baseUrl(HttpServletRequest request, String configuredBase) {
        if (configuredBase != null && !configuredBase.isBlank()) {
            return trimTrailingSlash(configuredBase.trim());
        }
        return scheme(request) + "://" + host(request);
    }

    /**
     * 解析指定公网端口的基础地址；主机取自当前请求 Host，端口由实例配置决定。
     *
     * @param request        请求
     * @param configuredBase 显式配置的对外基础地址，可空
     * @param publicPort     公网端口；<=0 表示沿用请求 Host 端口
     * @return 无尾部斜杠的基础地址
     */
    public static String baseUrl(HttpServletRequest request, String configuredBase, int publicPort) {
        if (configuredBase != null && !configuredBase.isBlank()) {
            return trimTrailingSlash(configuredBase.trim());
        }
        String scheme = scheme(request);
        String host = hostOnly(host(request));
        if (publicPort > 0) {
            boolean defaultPort = ("http".equals(scheme) && publicPort == 80)
                    || ("https".equals(scheme) && publicPort == 443);
            return scheme + "://" + host + (defaultPort ? "" : ":" + publicPort);
        }
        return scheme + "://" + host(request);
    }

    /**
     * 解析 Host 中的主机名（去除端口，保留 IPv6 方括号）。
     *
     * @param host host[:port]
     * @return 主机名
     */
    public static String hostOnly(String host) {
        if (host == null) {
            return "";
        }
        String value = host.trim();
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            return end >= 0 ? value.substring(0, end + 1) : value;
        }
        int colon = value.indexOf(':');
        return colon >= 0 ? value.substring(0, colon) : value;
    }

    /** 去除尾部斜杠。 */
    public static String trimTrailingSlash(String value) {
        if (value == null) {
            return "";
        }
        String result = value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    /** X-Forwarded-Host 无端口时补 X-Forwarded-Port（默认端口不补）。 */
    private static String withForwardedPort(String host, HttpServletRequest request) {
        String value = host.trim();
        if (value.isEmpty() || hasPort(value)) {
            return value;
        }
        String port = first(request.getHeader("X-Forwarded-Port"));
        if (port == null) {
            return value;
        }
        String scheme = scheme(request);
        boolean defaultPort = ("http".equals(scheme) && "80".equals(port))
                || ("https".equals(scheme) && "443".equals(port));
        return defaultPort ? value : value + ":" + port;
    }

    private static boolean hasPort(String host) {
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            return end >= 0 && end + 1 < host.length() && host.charAt(end + 1) == ':';
        }
        return host.indexOf(':') >= 0;
    }

    /** Forwarded 头参数解析（RFC 7239，取首段）。 */
    static String forwardedParam(String header, String key) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String firstEntry = header.split(",")[0];
        for (String part : firstEntry.split(";")) {
            int eq = part.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String k = part.substring(0, eq).trim();
            if (key.equalsIgnoreCase(k)) {
                return stripQuotes(part.substring(eq + 1).trim());
            }
        }
        return null;
    }

    private static String first(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String value = header.split(",")[0].trim();
        return value.isEmpty() ? null : stripQuotes(value);
    }

    private static String stripQuotes(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }
}
