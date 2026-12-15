/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.maas.gateway.config.AuthProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;

/**
 * JWT 签发与校验（HS256）。
 *
 * <p>分层：gateway/security。密钥经 SHA-256 归一为 32 字节，满足 HS256 强度要求。</p>
 */
@Component
public class JwtTokenService {

    /** 租户 claim 键。 */
    public static final String CLAIM_TENANT = "tenantId";

    /** 角色 claim 键。 */
    public static final String CLAIM_ROLE = "role";

    /** 数字用户 ID claim 键。 */
    public static final String CLAIM_USER_ID = "userId";

    /** 是否需强制修改密码 claim 键。 */
    public static final String CLAIM_MUST_CHANGE = "mustChangePassword";

    private final SecretKey key;
    private final long expireSeconds;
    private final long defaultTenantId;

    public JwtTokenService(AuthProperties properties) {
        this.key = Keys.hmacShaKeyFor(sha256(properties.getSecret()));
        this.expireSeconds = properties.getExpireSeconds();
        this.defaultTenantId = properties.getDefaultTenantId();
    }

    /**
     * 签发 token（默认租户 + 平台管理员角色）。
     *
     * @param username 用户名
     * @return JWT
     */
    public String issue(String username) {
        return issue(username, "PLATFORM_ADMIN", defaultTenantId);
    }

    /**
     * 签发 token。
     *
     * @param username 用户名
     * @param role     角色码
     * @param tenantId 租户 ID
     * @return JWT
     */
    public String issue(String username, String role, long tenantId) {
        return issue(username, role, tenantId, false);
    }

    /**
     * 签发 token（含强制改密标记）。
     *
     * @param username        用户名
     * @param role            角色码
     * @param tenantId        租户 ID
     * @param mustChangePassword 是否需强制修改密码
     * @return JWT
     */
    public String issue(String username, String role, long tenantId, boolean mustChangePassword) {
        return issue(username, 0L, role, tenantId, mustChangePassword);
    }

    /**
     * 签发 token（含数字用户 ID）。
     *
     * @param username 用户名
     * @param userId 数字用户 ID
     * @param role 角色码
     * @param tenantId 租户 ID
     * @param mustChangePassword 是否需强制改密
     * @return JWT
     */
    public String issue(String username, long userId, String role, long tenantId,
                        boolean mustChangePassword) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(username)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_TENANT, tenantId)
                .claim(CLAIM_ROLE, role)
                .claim(CLAIM_MUST_CHANGE, mustChangePassword)
                .issuedAt(new Date(now))
                .expiration(new Date(now + expireSeconds * 1000))
                .signWith(key)
                .compact();
    }

    /**
     * 校验并解析 token。
     *
     * @param token JWT
     * @return 声明
     * @throws io.jsonwebtoken.JwtException 校验失败
     */
    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    private static byte[] sha256(String secret) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /** 调试用：密钥指纹。 */
    static String fingerprint(String secret) {
        try {
            return HexFormat.of().formatHex(sha256(secret)).substring(0, 8);
        } catch (Exception ex) {
            return "?";
        }
    }
}
