/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.gateway.config.AuthProperties;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

/**
 * Refresh Session：Redis 中的滑动会话与轮换 refresh token。
 *
 * <p>分层：gateway/security。Access Token 保持无状态；Refresh Token 仅以 hash 形式入库。</p>
 */
@Component
public class RefreshSessionService {

    private static final String KEY_PREFIX = "auth:refresh:";
    private static final long ROTATE_GRACE_MILLIS = 60_000L;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ReactiveStringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AuthProperties properties;

    public RefreshSessionService(ReactiveStringRedisTemplate redis, ObjectMapper objectMapper,
                                 AuthProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /**
     * 创建会话并返回 cookie 值。
     *
     * @param username          用户名
     * @param role              角色
     * @param tenantId          租户
     * @param mustChangePassword 是否必须改密
     * @param remember          是否记住我
     * @return 会话与 cookie
     */
    public Mono<Issued> create(long userId, String username, String role, long tenantId,
                               boolean mustChangePassword, boolean remember) {
        long now = System.currentTimeMillis();
        String sid = UUID.randomUUID().toString();
        String secret = randomSecret();
        long absolute = now + absoluteSeconds(remember) * 1000;
        RefreshSession session = new RefreshSession(sid, userId, username, tenantId, role,
                mustChangePassword, remember, now, absolute, hash(secret), null, 0);
        return save(session).thenReturn(new Issued(session, sid + "." + secret, cookieMaxAge(session, now)));
    }

    /**
     * 轮换 refresh token 并延长空闲时间。
     *
     * @param cookieValue cookie 中的 sid.secret
     * @return 新会话与 cookie
     */
    public Mono<Issued> rotate(String cookieValue) {
        Parsed parsed = parse(cookieValue);
        if (parsed == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "会话已过期"));
        }
        return load(parsed.sid())
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "会话已过期")))
                .flatMap(session -> {
                    long now = System.currentTimeMillis();
                    if (now >= session.absoluteExpireAt()) {
                        return delete(session).then(Mono.error(
                                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "会话已过期")));
                    }
                    boolean current = matches(parsed.secret(), session.refreshHash());
                    boolean grace = session.previousHash() != null
                            && now < session.previousUntil()
                            && matches(parsed.secret(), session.previousHash());
                    if (!current && !grace) {
                        return delete(session).then(Mono.error(
                                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "会话已失效")));
                    }
                    String nextSecret = randomSecret();
                    RefreshSession next = new RefreshSession(session.sid(), session.userId(), session.username(),
                            session.tenantId(), session.role(), session.mustChangePassword(),
                            session.remember(), now, session.absoluteExpireAt(), hash(nextSecret),
                            session.refreshHash(), now + ROTATE_GRACE_MILLIS);
                    return save(next).thenReturn(new Issued(next,
                            session.sid() + "." + nextSecret, cookieMaxAge(next, now)));
                });
    }

    /**
     * 注销会话。
     *
     * @param cookieValue cookie 中的 sid.secret
     * @return 完成信号
     */
    public Mono<Void> revoke(String cookieValue) {
        Parsed parsed = parse(cookieValue);
        if (parsed == null) return Mono.empty();
        return load(parsed.sid()).flatMap(this::delete).switchIfEmpty(deleteSid(parsed.sid())).then();
    }

    /**
     * 撤销某用户全部会话（禁用/改密/角色变更）。
     *
     * @param tenantId 租户
     * @param username 用户名
     * @return 完成信号
     */
    public Mono<Void> revokeUser(long tenantId, String username) {
        String userKey = userKey(tenantId, username);
        return redis.opsForSet().members(userKey)
                .flatMap(sid -> load(sid)
                        .flatMap(this::delete)
                        .switchIfEmpty(deleteSid(sid)))
                .then(redis.delete(userKey))
                .then();
    }

    private Mono<Void> save(RefreshSession session) {
        long now = System.currentTimeMillis();
        long remaining = Math.max(1, Math.min(properties.getIdleSeconds(),
                (session.absoluteExpireAt() - now) / 1000));
        long indexTtl = Math.max(1, (session.absoluteExpireAt() - now) / 1000);
        return redis.opsForValue()
                .set(key(session.sid()), write(session), Duration.ofSeconds(remaining))
                .then(redis.opsForSet().add(userKey(session), session.sid()))
                .then(redis.expire(userKey(session), Duration.ofSeconds(indexTtl)))
                .then();
    }

    private Mono<RefreshSession> load(String sid) {
        return redis.opsForValue().get(key(sid)).map(this::read);
    }

    private Mono<Void> delete(RefreshSession session) {
        return redis.delete(key(session.sid()))
                .then(redis.opsForSet().remove(userKey(session), session.sid()))
                .then();
    }

    private Mono<Void> deleteSid(String sid) {
        return redis.delete(key(sid)).then();
    }

    private String write(RefreshSession session) {
        try {
            return objectMapper.writeValueAsString(session);
        } catch (Exception ex) {
            throw new IllegalStateException("refresh session serialization failed", ex);
        }
    }

    private RefreshSession read(String value) {
        try {
            return objectMapper.readValue(value, RefreshSession.class);
        } catch (Exception ex) {
            throw new IllegalStateException("refresh session parse failed", ex);
        }
    }

    private long absoluteSeconds(boolean remember) {
        return remember ? properties.getRememberSeconds() : properties.getAbsoluteSeconds();
    }

    private long cookieMaxAge(RefreshSession session, long now) {
        if (!session.remember()) {
            return -1;
        }
        return Math.max(0, (session.absoluteExpireAt() - now) / 1000);
    }

    private static String randomSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String value) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static boolean matches(String value, String expectedHash) {
        if (value == null || expectedHash == null) {
            return false;
        }
        return MessageDigest.isEqual(hash(value).getBytes(StandardCharsets.UTF_8),
                expectedHash.getBytes(StandardCharsets.UTF_8));
    }

    private static Parsed parse(String cookieValue) {
        if (cookieValue == null || cookieValue.isBlank()) {
            return null;
        }
        int dot = cookieValue.indexOf('.');
        if (dot <= 0 || dot == cookieValue.length() - 1) {
            return null;
        }
        return new Parsed(cookieValue.substring(0, dot), cookieValue.substring(dot + 1));
    }

    private static String key(String sid) {
        return KEY_PREFIX + sid;
    }

    private static String userKey(long tenantId, String username) {
        return KEY_PREFIX + "user:" + tenantId + ":" + username;
    }

    private static String userKey(RefreshSession session) {
        return userKey(session.tenantId(), session.username());
    }

    /** 持久化会话（仅存 refresh token hash）。 */
    public record RefreshSession(String sid, long userId, String username, long tenantId, String role,
                                 boolean mustChangePassword, boolean remember, long lastSeenAt,
                                 long absoluteExpireAt, String refreshHash, String previousHash,
                                 long previousUntil) {
    }

    /** 签发结果。 */
    public record Issued(RefreshSession session, String cookieValue, long cookieMaxAgeSeconds) {
    }

    private record Parsed(String sid, String secret) {
    }
}
