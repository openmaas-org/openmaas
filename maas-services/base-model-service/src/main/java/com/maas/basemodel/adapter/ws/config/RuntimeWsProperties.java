/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.ws.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 运行时 WS 配置。
 *
 * <p>分层：adapter/ws。对应 application.yml 的 {@code maas.runtime.*}。</p>
 */
@Component
@ConfigurationProperties(prefix = "maas.runtime")
public class RuntimeWsProperties {

    /** puller 连接鉴权用的静态 bootstrap token（M0）。 */
    private String authToken = "dev-bootstrap-token";

    /** 超过该秒数无心跳判定节点离线。 */
    private int heartbeatTimeoutSeconds = 90;

    /** 连接后未完成 AUTH 的存活上限（秒）。 */
    private int authTimeoutSeconds = 10;

    /** 心跳间隔（秒），AUTH_ACK 下发给客户端。 */
    private int heartbeatIntervalSeconds = 30;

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
}
