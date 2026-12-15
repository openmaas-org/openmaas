/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.config;

import com.maas.basemodel.domain.port.LicensePolicyPort;
import com.maas.basemodel.domain.vo.LicenseDecision;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 可配置的许可合规策略（{@code maas.model.asset.license.*}）。
 *
 * <p>分层：infrastructure。白名单命中 → 放行；黑名单命中 → 拒绝；
 * 未声明/未知 → 默认 warn（可用 {@code block-unknown=true} 改为拒绝）。</p>
 */
@Component
@ConfigurationProperties(prefix = "maas.model.asset.license")
public class ConfigurableLicensePolicy implements LicensePolicyPort {

    /** 放行白名单（matchType）。 */
    private Set<String> allowed = new LinkedHashSet<>(
            Set.of("apache", "mit", "bsd", "cc-by", "openrail"));

    /** 拒绝黑名单（matchType）。 */
    private Set<String> blocked = new LinkedHashSet<>();

    /** 未知/未声明许可是否直接拒绝（默认仅告警）。 */
    private boolean blockUnknown = false;

    @Override
    public LicenseDecision evaluate(String matchType) {
        String type = matchType == null ? "" : matchType.trim().toLowerCase();
        if (type.isEmpty() || "unknown".equals(type)) {
            return blockUnknown ? LicenseDecision.BLOCK : LicenseDecision.WARN;
        }
        if (blocked.contains(type)) {
            return LicenseDecision.BLOCK;
        }
        if (allowed.contains(type)) {
            return LicenseDecision.ALLOW;
        }
        return LicenseDecision.WARN;
    }

    public Set<String> getAllowed() { return allowed; }
    public void setAllowed(Set<String> allowed) { this.allowed = allowed == null ? new LinkedHashSet<>() : allowed; }
    public Set<String> getBlocked() { return blocked; }
    public void setBlocked(Set<String> blocked) { this.blocked = blocked == null ? new LinkedHashSet<>() : blocked; }
    public boolean isBlockUnknown() { return blockUnknown; }
    public void setBlockUnknown(boolean blockUnknown) { this.blockUnknown = blockUnknown; }
}
