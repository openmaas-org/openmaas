/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 业务规则引擎测试。
 */
class InferenceRouteRuleEngineTest {

    private final InferenceRouteRuleEngine engine =
            new InferenceRouteRuleEngine(new ObjectMapper());

    @Test
    void disabledWithoutRules() {
        assertFalse(engine.evaluate("{}", "", "", null).enabled());
    }

    @Test
    void emptyResponseFails() {
        InferenceRouteRuleEngine.RuleResult result =
                engine.evaluate(policy("{\"nonEmpty\":true}"), " ", "stop", null);
        assertTrue(result.enabled());
        assertFalse(result.passed());
    }

    @Test
    void requiredJsonKeyPassesAndFails() {
        String policy = policy("{\"json\":true,\"requiredKeys\":[\"answer\"]}");
        assertTrue(engine.evaluate(policy, "{\"answer\":\"ok\"}", "stop", null).passed());
        assertFalse(engine.evaluate(policy, "{\"other\":1}", "stop", null).passed());
    }

    @Test
    void emptyRequiredKeysDoesNotForceJson() {
        assertTrue(engine.evaluate(policy("{\"requiredKeys\":[]}"), "plain text", "stop", null).passed());
    }

    @Test
    void forbiddenPatternAndFinishReasonFail() {
        String policy = policy("{\"forbiddenPatterns\":[\"secret\"],"
                + "\"allowedFinishReasons\":[\"stop\"]}");
        assertFalse(engine.evaluate(policy, "secret", "length", null).passed());
    }

    private static String policy(String rules) {
        return "{\"rules\":" + rules + "}";
    }
}
