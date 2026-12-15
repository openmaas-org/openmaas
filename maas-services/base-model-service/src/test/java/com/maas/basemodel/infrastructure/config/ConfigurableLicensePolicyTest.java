/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.config;

import com.maas.basemodel.domain.vo.LicenseDecision;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 许可策略白/黑名单判定。 */
class ConfigurableLicensePolicyTest {

    private ConfigurableLicensePolicy policy(Set<String> allowed, Set<String> blocked,
                                             boolean blockUnknown) {
        ConfigurableLicensePolicy p = new ConfigurableLicensePolicy();
        p.setAllowed(allowed);
        p.setBlocked(blocked);
        p.setBlockUnknown(blockUnknown);
        return p;
    }

    @Test
    void whitelistAllows() {
        assertEquals(LicenseDecision.ALLOW,
                policy(Set.of("apache"), Set.of(), false).evaluate("apache"));
    }

    @Test
    void blacklistBlocks() {
        assertEquals(LicenseDecision.BLOCK,
                policy(Set.of("apache"), Set.of("cc-by-nc"), false).evaluate("cc-by-nc"));
    }

    @Test
    void customFallsToWarn() {
        assertEquals(LicenseDecision.WARN,
                policy(Set.of("apache"), Set.of(), false).evaluate("custom"));
    }

    @Test
    void unknownWarnsByDefaultButBlocksWhenConfigured() {
        assertEquals(LicenseDecision.WARN,
                policy(Set.of(), Set.of(), false).evaluate(null));
        assertEquals(LicenseDecision.BLOCK,
                policy(Set.of(), Set.of(), true).evaluate("unknown"));
    }
}
