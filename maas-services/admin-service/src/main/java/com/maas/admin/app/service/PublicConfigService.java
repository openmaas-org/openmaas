/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.adapter.web.dto.PublicConfigResponse;
import com.maas.common.web.PublicUrlResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 解析管理面公共访问配置。
 *
 * <p>浏览器 API 继续使用同源路径；绝对地址按当前请求 Host + 实例公网端口派生，
 * 支持多 IP/多域名/多实例场景。</p>
 */
@Service
public class PublicConfigService {

    private static final String API_PATH = "/api/v1";
    private static final String FILE_PATH = "/api/v1/files";
    private static final String WEBHOOK_PATH = "/api/v1/pipeline/triggers/webhook";

    private final String configuredBaseUrl;
    private final int publicPort;
    private final String instanceId;

    public PublicConfigService(@Value("${maas.public.base-url:}") String configuredBaseUrl,
                               @Value("${maas.public.port:${MAAS_PUBLIC_PORT:18080}}") int publicPort,
                               @Value("${maas.platform-instance-id:${MAAS_PLATFORM_INSTANCE_ID:default}}") String instanceId) {
        this.configuredBaseUrl = configuredBaseUrl;
        this.publicPort = publicPort;
        this.instanceId = instanceId == null || instanceId.isBlank() ? "default" : instanceId.trim();
    }

    /**
     * 按当前请求解析公共访问配置。
     *
     * @param request 当前请求
     * @return 公共访问配置
     */
    public PublicConfigResponse resolve(HttpServletRequest request) {
        String gatewayBase = PublicUrlResolver.baseUrl(request, configuredBaseUrl, publicPort);
        String wsScheme = gatewayBase.startsWith("https://") ? "wss://" : "ws://";
        String wsAuthority = gatewayBase.substring(gatewayBase.indexOf("://") + 3);
        return new PublicConfigResponse(
                instanceId,
                gatewayBase,
                gatewayBase + API_PATH,
                API_PATH,
                gatewayBase + FILE_PATH,
                FILE_PATH,
                wsScheme + wsAuthority,
                gatewayBase + WEBHOOK_PATH);
    }
}
