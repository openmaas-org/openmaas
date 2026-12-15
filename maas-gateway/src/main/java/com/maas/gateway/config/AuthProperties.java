/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 网关鉴权配置（前缀 {@code maas.gateway.auth}）。
 *
 * <p>分层：gateway/config。M0 使用 HS256 JWT；secret 建议 >=32 字节，生产用 Secret 注入。</p>
 */
@Component
@ConfigurationProperties(prefix = "maas.gateway.auth")
public class AuthProperties {

    /** 是否启用鉴权（本地默认 false，部署置 true）。 */
    private boolean enabled = false;

    /** JWT 签名密钥。 */
    private String secret = "maas-gateway-dev-secret-please-change-32bytes";

    /** Access Token 有效期（秒）。 */
    private long expireSeconds = 1800;

    /** 空闲会话超时（秒），活动刷新时重置。 */
    private long idleSeconds = 1800;

    /** 绝对会话上限（秒）。 */
    private long absoluteSeconds = 43200;

    /** 勾选“记住我”时的绝对会话上限（秒）。 */
    private long rememberSeconds = 604800;

    /** Refresh Cookie 名称。 */
    private String refreshCookieName = "maas_refresh";

    /** Refresh Cookie 是否仅 HTTPS。 */
    private boolean refreshCookieSecure = false;

    /** Refresh Cookie SameSite。 */
    private String refreshCookieSameSite = "Lax";

    /** 开发登录用户名。 */
    private String username = "admin";

    /** 静态登录密码；空=禁用静态账号（推荐，使用 admin-service 账号）。 */
    private String password = "";

    /** 默认租户 ID（单租户）。 */
    private long defaultTenantId = 0L;

    /** admin-service 内部鉴权地址（空=仅静态账号登录）。 */
    private String adminUri = "";

    /** 静态账号角色（默认平台管理员）。 */
    private String staticRole = "PLATFORM_ADMIN";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public long getExpireSeconds() {
        return expireSeconds;
    }

    public void setExpireSeconds(long expireSeconds) {
        this.expireSeconds = expireSeconds;
    }

    public long getIdleSeconds() {
        return idleSeconds;
    }

    public void setIdleSeconds(long idleSeconds) {
        this.idleSeconds = idleSeconds;
    }

    public long getAbsoluteSeconds() {
        return absoluteSeconds;
    }

    public void setAbsoluteSeconds(long absoluteSeconds) {
        this.absoluteSeconds = absoluteSeconds;
    }

    public long getRememberSeconds() {
        return rememberSeconds;
    }

    public void setRememberSeconds(long rememberSeconds) {
        this.rememberSeconds = rememberSeconds;
    }

    public String getRefreshCookieName() {
        return refreshCookieName;
    }

    public void setRefreshCookieName(String refreshCookieName) {
        this.refreshCookieName = refreshCookieName;
    }

    public boolean isRefreshCookieSecure() {
        return refreshCookieSecure;
    }

    public void setRefreshCookieSecure(boolean refreshCookieSecure) {
        this.refreshCookieSecure = refreshCookieSecure;
    }

    public String getRefreshCookieSameSite() {
        return refreshCookieSameSite;
    }

    public void setRefreshCookieSameSite(String refreshCookieSameSite) {
        this.refreshCookieSameSite = refreshCookieSameSite;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public long getDefaultTenantId() {
        return defaultTenantId;
    }

    public void setDefaultTenantId(long defaultTenantId) {
        this.defaultTenantId = defaultTenantId;
    }

    public String getAdminUri() {
        return adminUri;
    }

    public void setAdminUri(String adminUri) {
        this.adminUri = adminUri;
    }

    public String getStaticRole() {
        return staticRole;
    }

    public void setStaticRole(String staticRole) {
        this.staticRole = staticRole;
    }
}
