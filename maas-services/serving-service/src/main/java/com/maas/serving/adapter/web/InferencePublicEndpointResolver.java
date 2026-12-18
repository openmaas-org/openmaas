/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.web.PublicUrlResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 解析推理实例的浏览器/外部可达入口地址。
 *
 * <p>内部 worker 地址仍保存在 {@code endpointUrl}，用于 serving/eval 调用；
 * 本解析器只生成面向用户的网关 OpenAI 兼容入口基础地址（/v1），避免暴露容器内地址。</p>
 */
@Component
public class InferencePublicEndpointResolver {

    private static final String OPENAI_BASE_PATH = "/v1";

    private final String configuredBaseUrl;
    private final int publicPort;

    public InferencePublicEndpointResolver(
            @Value("${maas.public.base-url:}") String configuredBaseUrl,
            @Value("${maas.public.port:${MAAS_PUBLIC_PORT:18080}}") int publicPort) {
        this.configuredBaseUrl = configuredBaseUrl;
        this.publicPort = publicPort;
    }

    /** 按当前请求解析公开推理入口；非 Web 线程返回 null。 */
    public String resolve() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (!(attrs instanceof ServletRequestAttributes servletAttrs)) {
            return null;
        }
        HttpServletRequest request = servletAttrs.getRequest();
        return PublicUrlResolver.baseUrl(request, configuredBaseUrl, publicPort) + OPENAI_BASE_PATH;
    }
}
