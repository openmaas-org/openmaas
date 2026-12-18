/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import jakarta.servlet.http.HttpServletRequest;

/** 对外可达地址解析：配置 > X-Forwarded-* > Forwarded > Host。 */
public final class PublicUrlResolver {

    private PublicUrlResolver() {
    }

    /**
     * 解析对外 Host（host[:port]）。
     *
     * @param configured 配置的对外地址（可空）
     * @param request    请求
     * @return host[:port]
     */
    public static String host(String configured, HttpServletRequest request) {
        if (request != null) {
            String xfHost = first(request.getHeader("X-Forwarded-Host"));
            if (xfHost != null) {
                return xfHost;
            }
            String fwdHost = forwardedParam(request.getHeader("Forwarded"), "host");
            if (fwdHost != null) {
                return fwdHost;
            }
            String host = first(request.getHeader("Host"));
            if (host != null) {
                return host;
            }
        }
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        return "localhost:18080";
    }

    /**
     * 解析协议。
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
            return xf;
        }
        String fwd = forwardedParam(request.getHeader("Forwarded"), "proto");
        if (fwd != null) {
            return fwd;
        }
        String scheme = request.getScheme();
        return scheme == null || scheme.isBlank() ? "http" : scheme;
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
        String v = header.split(",")[0].trim();
        return v.isEmpty() ? null : stripQuotes(v);
    }

    private static String stripQuotes(String v) {
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }
}
