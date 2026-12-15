/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 图像生成平台策略读取（admin-service system_setting）。
 *
 * <p>分层：app/service。短 TTL 缓存；admin-service 不可用时回退本地配置，不影响任务。</p>
 */
@Service
public class ImageGenPolicyService {

    private static final Logger log = LoggerFactory.getLogger(ImageGenPolicyService.class);
    private static final long TTL_MS = 5_000L;
    private static final String NSFW_KEY = "imagegen.nsfw.enabled";

    private final RestClient client;
    private final ObjectMapper objectMapper;
    private final boolean fallbackNsfw;
    private final AtomicLong checkedAt = new AtomicLong(0);
    private volatile boolean cachedNsfw;

    public ImageGenPolicyService(
            @Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri,
            @Value("${maas.imagegen.postprocess.nsfw:false}") boolean fallbackNsfw,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
        this.fallbackNsfw = fallbackNsfw;
        this.cachedNsfw = fallbackNsfw;
        this.objectMapper = objectMapper;
    }

    /** 当前全局 NSFW 开关。 */
    public boolean nsfwEnabled() {
        long now = System.currentTimeMillis();
        long last = checkedAt.get();
        if (now - last <= TTL_MS) {
            return cachedNsfw;
        }
        synchronized (this) {
            if (now - checkedAt.get() <= TTL_MS) {
                return cachedNsfw;
            }
            cachedNsfw = readNsfw();
            checkedAt.set(now);
            return cachedNsfw;
        }
    }

    private boolean readNsfw() {
        try {
            String response = client.get()
                    .uri(uri -> uri.path("/internal/admin/settings")
                            .queryParam("tenantId", 0)
                            .queryParam("key", NSFW_KEY).build())
                    .retrieve().body(String.class);
            if (response == null || response.isBlank()) {
                return fallbackNsfw;
            }
            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt() != 0) {
                return fallbackNsfw;
            }
            String value = root.path("data").asText("");
            if (value.isBlank()) {
                return fallbackNsfw;
            }
            return "true".equalsIgnoreCase(value) || "1".equals(value);
        } catch (Exception ex) {  // noqa: BLE001 - 设置服务不可用不阻塞任务
            log.debug("[IMAGEGEN POLICY] read failed, fallback={}: {}", fallbackNsfw, ex.getMessage());
            return fallbackNsfw;
        }
    }
}
