/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 数据集许可策略：由 matchType 判定 allow/warn/block（block 阻止数据集被调度引用）。
 *
 * <p>配置：`maas.dataset.asset.license.blocked`（逗号分隔 matchType）、
 * `allow-noncommercial`（内部训练是否允许 NC 许可，默认 false）、`block-unknown`。</p>
 */
@Component
public class DatasetLicensePolicy {

    private final Set<String> blocked;
    private final boolean blockUnknown;
    private final boolean allowNoncommercial;

    public DatasetLicensePolicy(
            @Value("${maas.dataset.asset.license.blocked:cc-by-nc}") String blocked,
            @Value("${maas.dataset.asset.license.block-unknown:false}") boolean blockUnknown,
            @Value("${maas.dataset.asset.license.allow-noncommercial:false}") boolean allowNoncommercial) {
        this.blocked = Arrays.stream(blocked.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(String::toLowerCase).collect(Collectors.toSet());
        this.blockUnknown = blockUnknown;
        this.allowNoncommercial = allowNoncommercial;
    }

    /** 由 matchType 判定：block / warn / allow。 */
    public String evaluate(String matchType) {
        if (matchType == null || matchType.isBlank() || "unknown".equalsIgnoreCase(matchType)) {
            return blockUnknown ? "block" : "warn";
        }
        String normalized = matchType.toLowerCase();
        if (allowNoncommercial && (normalized.contains("nc") || normalized.contains("noncommercial"))) {
            return "warn";
        }
        return blocked.contains(normalized) ? "block" : "allow";
    }

    /** 是否可调度（非 block 且已 ready/warn）。 */
    public boolean schedulable(String scanStatus, String scanDisposition) {
        if ("block".equalsIgnoreCase(scanDisposition) || "quarantine".equalsIgnoreCase(scanDisposition)) {
            return false;
        }
        return "ready".equalsIgnoreCase(scanStatus) || "warn".equalsIgnoreCase(scanStatus);
    }
}
