/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据集许可策略测试。 */
class DatasetLicensePolicyTest {

    @Test
    void blockByMatchType() {
        DatasetLicensePolicy policy = new DatasetLicensePolicy("cc-by-nc,custom", false, false);
        assertEquals("block", policy.evaluate("cc-by-nc"));
        assertEquals("allow", policy.evaluate("apache"));
        assertEquals("warn", policy.evaluate(null));
        assertEquals("warn", policy.evaluate(""));
    }

    @Test
    void blockUnknown() {
        DatasetLicensePolicy policy = new DatasetLicensePolicy("", true, false);
        assertEquals("block", policy.evaluate("unknown"));
        assertEquals("block", policy.evaluate(null));
    }

    @Test
    void allowNoncommercialAsWarn() {
        DatasetLicensePolicy policy = new DatasetLicensePolicy("cc-by-nc", false, true);
        assertEquals("warn", policy.evaluate("cc-by-nc"));
        assertEquals("warn", policy.evaluate("noncommercial"));
    }

    @Test
    void schedulable() {
        DatasetLicensePolicy policy = new DatasetLicensePolicy("cc-by-nc", false, false);
        assertTrue(policy.schedulable("ready", "allow"));
        assertTrue(policy.schedulable("warn", "warn"));
        assertFalse(policy.schedulable("blocked", "block"));
        assertFalse(policy.schedulable("quarantined", "quarantine"));
        assertFalse(policy.schedulable("failed", "block"));
    }
}
