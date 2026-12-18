/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 对外地址解析优先级。 */
class PublicUrlResolverTest {

    @Test
    void requestHostWinsOverConfigured() {
        var req = new MockHttpServletRequest();
        req.addHeader("Host", "192.0.2.20:18080");
        assertEquals("192.0.2.20:18080", PublicUrlResolver.host("192.0.2.30:18080", req));
    }

    @Test
    void configuredFallbackWithoutRequestHost() {
        var req = new MockHttpServletRequest();
        assertEquals("192.0.2.30:18080", PublicUrlResolver.host("192.0.2.30:18080", req));
    }

    @Test
    void forwardedHeaderFallback() {
        var req = new MockHttpServletRequest();
        req.addHeader("Host", "maas-gateway:8080");
        req.addHeader("Forwarded", "proto=http;host=\"192.0.2.30:18080\";for=\"1.2.3.4\"");
        assertEquals("192.0.2.30:18080", PublicUrlResolver.host("", req));
        assertEquals("http", PublicUrlResolver.scheme(req));
    }

    @Test
    void xForwardedHostWinsOverForwarded() {
        var req = new MockHttpServletRequest();
        req.addHeader("X-Forwarded-Host", "10.0.0.5:18080");
        req.addHeader("Forwarded", "host=\"192.0.2.30:18080\"");
        assertEquals("10.0.0.5:18080", PublicUrlResolver.host(null, req));
    }
}
