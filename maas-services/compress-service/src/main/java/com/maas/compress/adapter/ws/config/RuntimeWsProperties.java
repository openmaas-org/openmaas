/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 运行时 WS 配置（前缀 {@code maas.runtime}）。
 *
 * <p>分层：adapter/ws。</p>
 */
@Component
@ConfigurationProperties(prefix = "maas.runtime")
public class RuntimeWsProperties {

    /** hub 鉴权静态 token。 */
    private String authToken = "dev-bootstrap-token";

    /** 心跳超时（秒）判定离线。 */
    private int heartbeatTimeoutSeconds = 90;

    /** AUTH 超时（秒）。 */
    private int authTimeoutSeconds = 10;

    /** 心跳间隔（秒）。 */
    private int heartbeatIntervalSeconds = 30;

    /** TASK_ASSIGN 默认超时（秒）。 */
    private int defaultTimeoutSeconds = 86400;

    public String getAuthToken() {
        return authToken;
    }

    public void setAuthToken(String authToken) {
        this.authToken = authToken;
    }

    public int getHeartbeatTimeoutSeconds() {
        return heartbeatTimeoutSeconds;
    }

    public void setHeartbeatTimeoutSeconds(int heartbeatTimeoutSeconds) {
        this.heartbeatTimeoutSeconds = heartbeatTimeoutSeconds;
    }

    public int getAuthTimeoutSeconds() {
        return authTimeoutSeconds;
    }

    public void setAuthTimeoutSeconds(int authTimeoutSeconds) {
        this.authTimeoutSeconds = authTimeoutSeconds;
    }

    public int getHeartbeatIntervalSeconds() {
        return heartbeatIntervalSeconds;
    }

    public void setHeartbeatIntervalSeconds(int heartbeatIntervalSeconds) {
        this.heartbeatIntervalSeconds = heartbeatIntervalSeconds;
    }

    public int getDefaultTimeoutSeconds() {
        return defaultTimeoutSeconds;
    }

    public void setDefaultTimeoutSeconds(int defaultTimeoutSeconds) {
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
    }
}
