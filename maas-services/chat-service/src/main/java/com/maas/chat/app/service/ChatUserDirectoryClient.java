/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.chat.adapter.web.dto.ChatUserView;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** 通过 admin-service 内部用户目录查询同租户用户。 */
@Service
public class ChatUserDirectoryClient {

    private final RestClient client;

    public ChatUserDirectoryClient(@Value("${maas.chat.admin-uri:http://admin-service:8090}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder()
                .baseUrl(trim(baseUrl))
                .requestFactory(factory)
                .build();
    }

    /**
     * 搜索同租户用户。
     *
     * @param tenantId 租户 ID
     * @param q        关键词
     * @return 用户
     */
    public List<ChatUserView> search(long tenantId, String q) {
        JsonNode root = client.get()
                .uri(uri -> uri.path("/internal/admin/users/search")
                        .queryParam("tenantId", tenantId)
                        .queryParam("q", q == null ? "" : q)
                        .queryParam("limit", 20)
                        .build())
                .retrieve()
                .body(JsonNode.class);
        if (root == null || root.path("code").asInt(0) != 0) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE, "用户目录暂不可用");
        }
        List<ChatUserView> rows = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            rows.add(new ChatUserView(item.path("id").asLong(), item.path("username").asText(),
                    item.path("displayName").asText()));
        }
        return rows;
    }

    /**
     * 按用户名查找同租户用户。
     *
     * @param tenantId 租户 ID
     * @param username 用户名
     * @return 用户
     */
    public ChatUserView findByUsername(long tenantId, String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        for (ChatUserView user : search(tenantId, username)) {
            if (username.equals(user.username())) {
                return user;
            }
        }
        return null;
    }

    /**
     * 查询单个用户。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @return 用户
     */
    public ChatUserView get(long tenantId, long userId) {
        JsonNode root = client.get()
                .uri(uri -> uri.path("/internal/admin/users/{id}")
                        .queryParam("tenantId", tenantId)
                        .build(userId))
                .retrieve()
                .body(JsonNode.class);
        if (root == null || root.path("code").asInt(0) != 0) {
            return null;
        }
        JsonNode data = root.path("data");
        return new ChatUserView(data.path("id").asLong(), data.path("username").asText(),
                data.path("displayName").asText());
    }

    private static String trim(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
