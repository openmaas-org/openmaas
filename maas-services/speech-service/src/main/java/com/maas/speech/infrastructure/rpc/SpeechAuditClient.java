/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.speech.domain.entity.SpeechJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** best-effort 写入 admin.audit_log；不含原文/音频/转写。 */
@Component
public class SpeechAuditClient {

    private static final Logger log = LoggerFactory.getLogger(SpeechAuditClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public SpeechAuditClient(@Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri,
                             ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
        this.objectMapper = objectMapper;
    }

    /** 记录语音任务动作。 */
    public void record(SpeechJob job, String action, Map<String, Object> detail) {
        recordAction(job.getTenantId(), job.getUserId(), String.valueOf(job.getId()), action, detail);
    }

    /** 记录无单条任务的聚合动作（如清空历史）。 */
    public void recordAction(long tenantId, String userId, String action,
                             Map<String, Object> detail) {
        recordAction(tenantId, userId, null, action, detail);
    }

    private void recordAction(long tenantId, String userId, String resourceId,
                              String action, Map<String, Object> detail) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId);
        body.put("userId", userId);
        body.put("username", userId);
        body.put("action", action);
        body.put("resource", "speech_job");
        if (resourceId != null) {
            body.put("resourceId", resourceId);
        }
        try {
            body.put("detailJson", objectMapper.writeValueAsString(detail));
            client.post().uri("/internal/admin/audit").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[SPEECH AUDIT] write failed action={} resourceId={}: {}",
                    action, resourceId, ex.getMessage());
        }
    }
}
