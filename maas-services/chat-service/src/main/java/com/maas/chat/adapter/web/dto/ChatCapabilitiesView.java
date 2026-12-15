/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web.dto;

import java.time.OffsetDateTime;

/**
 * 对话应用能力快照。
 *
 * <p>M0a 起反映配置 + 下游健康/队列；status=available/degraded/unavailable。</p>
 */
public record ChatCapabilitiesView(
        String app,
        String phase,
        boolean enabled,
        boolean demoEnabled,
        String llmProvider,
        CapabilityView asr,
        CapabilityView tts,
        CapabilityView imagegen,
        OffsetDateTime checkedAt) {

    /** 单个能力状态。 */
    public record CapabilityView(
            String status,
            String reason,
            Integer workerCount,
            Long queueDepth) {
    }
}
