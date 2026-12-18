/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 公共地址解析单测。 */
class PublicUrlResolverTest {

    @Test
    void forwardedHostWinsOverHost() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Host", "gateway:8080");
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "maas.example.com");
        assertEquals("https://maas.example.com:18080", PublicUrlResolver.baseUrl(request, "", 18080));
    }

    @Test
    void requestHostIsUsedWhenNoForwardedHeader() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Host", "192.0.2.20:5173");
        assertEquals("http://192.0.2.20:18080", PublicUrlResolver.baseUrl(request, "", 18080));
    }

    @Test
    void configuredBaseWins() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Host", "192.0.2.20:18080");
        assertEquals("https://maas.example.com",
                PublicUrlResolver.baseUrl(request, "https://maas.example.com/", 18080));
    }

    @Test
    void minioEndpointUsesRequestHostAndPort() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Host", "192.0.2.20:5173");
        MinioPublicEndpointResolver resolver = new MinioPublicEndpointResolver("", 19000);
        assertEquals("http://192.0.2.20:19000", resolver.resolve(request));
    }

    @Test
    void minioEndpointConfiguredOverrideWins() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Host", "192.0.2.20:5173");
        MinioPublicEndpointResolver resolver = new MinioPublicEndpointResolver(
                "https://minio.example.com", 19000);
        assertEquals("https://minio.example.com", resolver.resolve(request));
    }
}
