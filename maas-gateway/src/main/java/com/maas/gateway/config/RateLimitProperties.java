/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 网关限流配置（前缀 {@code maas.gateway.ratelimit}）。
 *
 * <p>分层：gateway/config。基于 Redis 的固定窗口计数（M0）。</p>
 */
@Component
@ConfigurationProperties(prefix = "maas.gateway.ratelimit")
public class RateLimitProperties {

    /** 是否启用限流（需要 Redis）。 */
    private boolean enabled = false;

    /** 窗口内允许的请求数上限。 */
    private long burstCapacity = 100;

    /** 窗口长度（秒）。 */
    private long windowSeconds = 1;

    /** 不限流路径前缀（默认排除 WebSocket/健康/内部接口）。 */
    private List<String> excludePaths = new ArrayList<>(Arrays.asList("/ws/", "/actuator", "/internal"));

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getBurstCapacity() {
        return burstCapacity;
    }

    public void setBurstCapacity(long burstCapacity) {
        this.burstCapacity = burstCapacity;
    }

    public long getWindowSeconds() {
        return windowSeconds;
    }

    public void setWindowSeconds(long windowSeconds) {
        this.windowSeconds = windowSeconds;
    }

    public List<String> getExcludePaths() {
        return excludePaths;
    }

    public void setExcludePaths(List<String> excludePaths) {
        this.excludePaths = excludePaths;
    }
}
