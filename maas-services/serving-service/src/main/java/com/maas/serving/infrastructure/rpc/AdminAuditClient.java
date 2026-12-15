/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.web.security.UserContext;
import com.maas.serving.domain.port.ModelServiceAuditPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理面审计客户端。
 *
 * <p>分层：infrastructure。模型体验调用以 best-effort 写入 admin.audit_log；
 * 审计失败只告警，不阻断体验调用。</p>
 */
@Component
public class AdminAuditClient implements ModelServiceAuditPort {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public AdminAuditClient(@Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri,
                            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
        this.objectMapper = objectMapper;
    }

    /**
     * 记录平台内体验调用审计。
     *
     * @param action     动作，如 chat/imagegen
     * @param resource   资源类型
     * @param resourceId 资源 ID
     * @param detail     安全摘要，不得包含 prompt 明文/凭据
     */
    @Override
    public void record(String action, String resource, String resourceId, Map<String, Object> detail) {
        UserContext context = UserContext.get();
        if (context == null) {
            return;
        }
        recordForUser(context.getTenantId(), context.getUserId(), context.getUsername(),
                action, resource, resourceId, detail);
    }

    /**
     * 以显式用户记录审计（用于异步任务完成/失败等无 UserContext 场景）。
     *
     * @param tenantId   租户 ID
     * @param userId     操作者 ID
     * @param username   操作者用户名
     * @param action     动作
     * @param resource   资源类型
     * @param resourceId 资源 ID
     * @param detail     安全摘要
     */
    @Override
    public void recordForUser(Long tenantId, String userId, String username, String action,
                              String resource, String resourceId, Map<String, Object> detail) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", tenantId == null ? 0L : tenantId);
        body.put("userId", userId);
        body.put("username", username);
        body.put("action", action);
        body.put("resource", resource);
        body.put("resourceId", resourceId);
        try {
            body.put("detailJson", objectMapper.writeValueAsString(detail));
            client.post().uri("/internal/admin/audit").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[AUDIT] write failed action={} resource={} id={}: {}",
                    action, resource, resourceId, ex.getMessage());
        }
    }
}
