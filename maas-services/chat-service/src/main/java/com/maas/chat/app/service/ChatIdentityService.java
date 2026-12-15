/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.maas.chat.adapter.web.dto.ChatUserView;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 当前用户 ID 解析。
 *
 * <p>网关注入的 {@code X-User-Id} 历史上是用户名；本地直连测试可能是数字 ID。
 * 数字直接使用；用户名通过 admin-service 目录解析为数字 ID 并缓存 5 分钟。</p>
 */
@Service
public class ChatIdentityService {

    private static final long TTL_MS = 5 * 60 * 1000L;

    private final ChatUserDirectoryClient directory;
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public ChatIdentityService(ChatUserDirectoryClient directory) {
        this.directory = directory;
    }

    @PostConstruct
    void bind() {
        CurrentUser.bind(this::currentUserId);
    }

    /** 当前用户数字 ID。 */
    public long currentUserId() {
        UserContext context = UserContext.get();
        if (context == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "未认证");
        }
        String raw = context.getUserId();
        if (raw != null && raw.matches("\\d+")) {
            return Long.parseLong(raw);
        }
        String username = context.getUsername() == null || context.getUsername().isBlank()
                ? raw : context.getUsername();
        if (username == null || username.isBlank()) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "未认证");
        }
        long tenantId = TenantContext.getTenantId();
        String key = tenantId + ":" + username;
        CacheEntry cached = cache.get(key);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expiresAt > now) {
            return cached.userId;
        }
        ChatUserView user = directory.findByUsername(tenantId, username);
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "用户不存在或用户目录不可用");
        }
        cache.put(key, new CacheEntry(user.id(), now + TTL_MS));
        return user.id();
    }

    /** 定期清理过期用户目录缓存。 */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${maas.chat.identity-cache-clean-ms:300000}")
    public void cleanupCache() {
        long now = System.currentTimeMillis();
        cache.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now);
    }

    private record CacheEntry(long userId, long expiresAt) {
    }
}
