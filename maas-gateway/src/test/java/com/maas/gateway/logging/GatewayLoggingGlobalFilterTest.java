/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.logging;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

import static org.assertj.core.api.Assertions.assertThat;

/** 网关链路日志：仅打印 X-* 头且敏感值脱敏。 */
class GatewayLoggingGlobalFilterTest {

    private final GatewayLoggingGlobalFilter filter = new GatewayLoggingGlobalFilter();

    @Test
    void printsOnlyXHeadersAndMasksSensitiveValues() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/v1/x")
                .header(HttpHeaders.AUTHORIZATION, "Bearer super-secret-token")
                .header("Cookie", "oc_locale=zh")
                .header("X-User-Permissions", "{\"*\":[\"*\"]}")
                .header("X-Tenant-Id", "0")
                .header("X-User-Id", "admin")
                .build();

        String out = filter.xHeaders(request).toLowerCase();

        assertThat(out).contains("x-tenant-id=0").contains("x-user-id=admin");
        assertThat(out).contains("x-user-permissions=***");
        assertThat(out).doesNotContain("super-secret-token").doesNotContain("oc_locale");
    }
}
