/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.serving.domain.repository.InferenceRouteQualitySampleRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Judge 抽样比例测试。
 */
class InferenceRouteQualityServiceTest {

    private final InferenceRouteQualitySampleRepository samples =
            mock(InferenceRouteQualitySampleRepository.class);

    @Test
    void fullRateAlwaysSamples() {
        assertTrue(service(1.0).shouldSample(null));
    }

    @Test
    void zeroRateNeverSamples() {
        assertFalse(service(0).shouldSample(null));
    }

    @Test
    void policyOverrideDisablesSampling() {
        assertFalse(service(1.0).shouldSample("{\"qualitySampleRate\":0}"));
    }

    private InferenceRouteQualityService service(double rate) {
        ObjectMapper mapper = new ObjectMapper();
        return new InferenceRouteQualityService(mock(InferenceRouteService.class), samples,
                new InferenceRouteRuleEngine(mapper), mapper,
                "http://127.0.0.1:9/v1", "judge", "", rate, 500);
    }
}
