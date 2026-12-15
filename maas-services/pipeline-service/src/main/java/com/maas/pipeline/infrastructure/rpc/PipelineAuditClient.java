/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流水线审计客户端。
 *
 * <p>分层：infrastructure。写 admin 审计；失败不阻断业务。</p>
 */
@Component
public class PipelineAuditClient {

    private static final Logger log = LoggerFactory.getLogger(PipelineAuditClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public PipelineAuditClient(@Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri,
                               ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
        this.objectMapper = objectMapper;
    }

    /** 记录运行操作审计。 */
    public void record(String action, String runId, Map<String, Object> detail) {
        UserContext context = UserContext.get();
        Long tenantId = context == null || context.getTenantId() == null
                ? TenantContext.getTenantId() : context.getTenantId();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId);
        body.put("userId", context == null ? null : context.getUserId());
        body.put("username", context == null ? "executor" : context.getUsername());
        body.put("action", action);
        body.put("resource", "pipeline_run");
        body.put("resourceId", runId);
        try {
            body.put("detailJson", objectMapper.writeValueAsString(detail == null ? Map.of() : detail));
            client.post().uri("/internal/admin/audit").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[PIPELINE AUDIT] run={} action={} failed: {}", runId, action, ex.getMessage());
        }
    }
}
