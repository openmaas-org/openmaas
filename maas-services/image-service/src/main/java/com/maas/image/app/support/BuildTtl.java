/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** 构建各 phase 的 TTL（心跳超时）与取消清理 TTL（ADR-0012 §6）。 */
@Component
public class BuildTtl {

    private final Duration validating;
    private final Duration planning;
    private final Duration building;
    private final Duration pushing;
    private final Duration cancelling;

    public BuildTtl(
            @Value("${maas.image.build.ttl.validating-ms:300000}") long validatingMs,
            @Value("${maas.image.build.ttl.planning-ms:300000}") long planningMs,
            @Value("${maas.image.build.ttl.building-ms:3600000}") long buildingMs,
            @Value("${maas.image.build.ttl.pushing-ms:600000}") long pushingMs,
            @Value("${maas.image.build.ttl.cancelling-ms:300000}") long cancellingMs) {
        this.validating = Duration.ofMillis(validatingMs);
        this.planning = Duration.ofMillis(planningMs);
        this.building = Duration.ofMillis(buildingMs);
        this.pushing = Duration.ofMillis(pushingMs);
        this.cancelling = Duration.ofMillis(cancellingMs);
    }

    /** 指定 phase 的 TTL。 */
    public Duration forPhase(String phase) {
        if (phase == null) {
            return building;
        }
        return switch (phase.toLowerCase()) {
            case "validating" -> validating;
            case "planning" -> planning;
            case "pushing" -> pushing;
            default -> building;
        };
    }

    /** 取消清理 TTL。 */
    public Duration cancelling() {
        return cancelling;
    }
}
