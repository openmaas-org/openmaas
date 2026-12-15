/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.rpc;

import com.maas.common.core.tenant.TenantContext;
import com.maas.eval.domain.port.ArtifactSummaryWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * 基于 HTTP 的评测摘要回写器（调 artifact-service）。
 *
 * <p>分层：infrastructure。</p>
 */
@Component
public class HttpArtifactSummaryWriter implements ArtifactSummaryWriter {

    private final RestClient client;

    public HttpArtifactSummaryWriter(
            @Value("${maas.services.artifact-uri:http://localhost:8084}") String artifactUri) {
        this.client = RestClient.builder().baseUrl(artifactUri).build();
    }

    @Override
    public void write(Long artifactId, String summaryJson) {
        client.post().uri("/api/v1/artifacts/" + artifactId + "/eval-summary")
                .header("X-Tenant-Id", String.valueOf(TenantContext.getTenantId()))
                .body(Map.of("evalSummaryJson", summaryJson))
                .retrieve()
                .toBodilessEntity();
    }
}
