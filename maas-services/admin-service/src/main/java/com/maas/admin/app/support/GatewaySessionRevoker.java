/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.support;

import com.maas.admin.domain.entity.AdminUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * 通知网关撤销用户 refresh session（禁用/改密/角色变更）。
 *
 * <p>分层：app/support。内部 HTTP 调用失败只记录告警，不回滚管理操作。</p>
 */
@Component
public class GatewaySessionRevoker {

    private static final Logger log = LoggerFactory.getLogger(GatewaySessionRevoker.class);

    private final RestClient client;
    private final String internalToken;

    public GatewaySessionRevoker(
            @Value("${maas.gateway.internal-uri:}") String gatewayUri,
            @Value("${maas.internal.token:}") String internalToken) {
        this.client = gatewayUri == null || gatewayUri.isBlank()
                ? null : RestClient.builder().baseUrl(gatewayUri).build();
        this.internalToken = internalToken;
    }

    /** 撤销指定用户全部会话。 */
    public void revoke(AdminUser user) {
        if (client == null || user == null) return;
        try {
            client.post().uri("/internal/auth/sessions/revoke")
                    .header("X-Internal-Token", internalToken == null ? "" : internalToken)
                    .body(Map.of("tenantId", user.getTenantId(), "username", user.getUsername()))
                    .retrieve()
                    .toBodilessEntity();
            log.info("[ADMIN AUTH] revoked sessions tenant={} user={}",
                    user.getTenantId(), user.getUsername());
        } catch (Exception ex) {
            log.warn("[ADMIN AUTH] revoke sessions failed tenant={} user={}: {}",
                    user.getTenantId(), user.getUsername(), ex.getMessage());
        }
    }
}
