/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 构建 phase 规范化（B0）。 */
class BuildPhaseTest {

    @Test
    void normalizeKnownAndUnknown() {
        assertEquals("validating", BuildPhase.normalize("VALIDATING"));
        assertEquals("planning", BuildPhase.normalize("Planning"));
        assertEquals("pushing", BuildPhase.normalize("pushing"));
        assertEquals("building", BuildPhase.normalize(null));
        assertEquals("building", BuildPhase.normalize("weird-value"));
    }

    @Test
    void isKnown() {
        assertTrue(BuildPhase.isKnown("building"));
        assertTrue(BuildPhase.isKnown("PUSHING"));
        assertFalse(BuildPhase.isKnown("weird"));
        assertFalse(BuildPhase.isKnown(null));
    }
}
